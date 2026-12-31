package com.simplejim.tracker.data

import androidx.room.withTransaction
import com.simplejim.tracker.Vo2Reading
import com.simplejim.tracker.Vo2Source
import com.simplejim.tracker.standards.LifterProfile
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A partial or outdated profile never changes the stored strings for its valid siblings. */
class AppSettings internal constructor(row: SettingsRow?) {
    val group = if (row?.group == "F") "F" else "M"
    val profile = LifterProfile.parse(
        row?.sex.orEmpty(), row?.age.orEmpty(), row?.bodyweight.orEmpty(), row?.weightUnit.orEmpty(),
    )
    val vo2 = row?.reading()
    val designKey = row?.design
    val themeKey = row?.theme
}

private fun SettingsRow.reading(): Vo2Reading? {
    val source = Vo2Source.entries.firstOrNull { it.name == vo2Source } ?: return null
    val value = Vo2Reading.parseValue(vo2Value ?: return null) ?: return null
    val day = runCatching { LocalDate.parse(vo2Day ?: return null) }.getOrNull() ?: return null
    return Vo2Reading(source, value, day)
}

private fun SettingsRow.withReading(value: Vo2Reading?) = copy(
    vo2Source = value?.source?.name, vo2Value = value?.value?.toString(), vo2Day = value?.day?.toString(),
)

/** One queue per database. Writes survive rotation and closing a particular editor. */
class AppSettingsStore internal constructor(private val database: WorkoutDatabase) {
    private val scope = CoroutineScope(Dispatchers.IO)
    private var row: SettingsRow? = null
    private val displayed = MutableStateFlow(AppSettings(null))
    val values = displayed.asStateFlow()
    private var lastWrite: Job? = null
    private val failed = MutableStateFlow(false)
    val saveFailed = failed.asStateFlow()

    /** Called off main at startup. A rotating activity must not replace a pending choice. */
    @Synchronized
    internal fun load() {
        if (row == null) show(database.settingsDao().read())
    }

    private fun show(value: SettingsRow?) {
        row = value
        displayed.value = AppSettings(value)
    }

    fun saveDesign(key: String) = change { copy(design = key) }
    fun saveTheme(key: String) = change { copy(theme = key) }
    fun saveGroup(key: String) = change { copy(group = key) }
    fun saveVo2(value: Vo2Reading?) = change { withReading(value) }
    fun saveProfile(value: LifterProfile?) = change {
        val profile = copy(
            sex = value?.sex, age = value?.age?.toString(),
            bodyweight = value?.weight?.toPlainString(), weightUnit = value?.weightUnit,
        )
        if (value == null) profile.withReading(null) else profile
    }

    @Synchronized
    private fun change(edit: SettingsRow.() -> SettingsRow) {
        val current = checkNotNull(row)
        val next = current.edit()
        if (next == current && !failed.value) return
        show(next)
        enqueue(next)
    }

    @Synchronized
    fun retry() {
        if (failed.value) enqueue(checkNotNull(row))
    }

    private fun enqueue(next: SettingsRow) {
        val previous = lastWrite
        failed.value = false
        lastWrite = scope.launch {
            previous?.join()
            try {
                database.withTransaction {
                    val dao = database.settingsDao()
                    val now = System.currentTimeMillis()
                    check(dao.update(next.copy(updatedAt = now)) == 1)
                    check(dao.markPending(now) == 1)
                }
                failed.value = false
            } catch (_: Exception) {
                // A later edit retries all choices together. Until then, stop backup and restore.
                failed.value = true
            }
        }
    }

    /** Call before taking a snapshot, outside any Room transaction. */
    suspend fun flush() {
        while (true) {
            val pending = synchronized(this) { lastWrite }
            pending?.join()
            synchronized(this) {
                if (lastWrite === pending) {
                    check(!failed.value) { "Settings are not saved" }
                    return
                }
            }
        }
    }

    /** The restore screen disables edits from the initial flush until reload completes. */
    suspend fun reload() {
        flush()
        try {
            val restored = database.withTransaction { database.settingsDao().read() }
            synchronized(this) { show(restored) }
        } catch (failure: Exception) {
            // A committed restore may already have replaced these choices. Never reuse old values.
            synchronized(this) { show(null) }
            throw failure
        }
    }
}
