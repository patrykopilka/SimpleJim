package com.simplejim.tracker.data

import android.content.Context
import android.util.Xml
import androidx.sqlite.db.SupportSQLiteDatabase
import com.simplejim.tracker.scoring.isLegacyBenchName
import java.io.DataInputStream
import java.io.IOException
import java.nio.file.Files
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

internal const val MAX_REVIEW_INPUT_BYTES = 8 * 1024 * 1024
private const val SETS = "set_reviews"
private const val RUNS = "run_reviews"
private const val BENCH = "bench_rollout"
private const val BENCH_IDS = "bench_session_ids"
private val runFlags = setOf("all_out", "confirmed", "excluded")

class ReviewInputFailure(cause: Exception) : IllegalStateException("Cannot preserve legacy reviews", cause)

/**
 * Only used in 3 → 4. Calling getSharedPreferences can restore .bak and change
 * the source files, or silently replace a malformed map with an empty one.
 * Freeze the Android typed XML instead. A .bak is the last committed version.
 */
internal class LegacyReviews private constructor(
    private val sets: Input,
    private val runs: Input,
    private val bench: Input,
) {
    companion object {
        fun capture(context: Context): LegacyReviews {
            val files = try {
                readReviewFiles(context)
            } catch (failure: IOException) {
                throw ReviewInputFailure(failure)
            } catch (failure: SecurityException) {
                throw ReviewInputFailure(failure)
            }
            fun freeze(name: String) = Input(name, files["$name.xml"], files["$name.xml.bak"])
            return LegacyReviews(freeze(SETS), freeze(RUNS), freeze(BENCH))
        }

        fun empty() = LegacyReviews(Input(SETS), Input(RUNS), Input(BENCH))
    }

    /** All writes are in Room's upgrade transaction. No mutable state survives a retry. */
    fun apply(db: SupportSQLiteDatabase, now: Long) {
        val complete = db.compileStatement("UPDATE workout_exercise SET legacy_paused_bench=1 WHERE id=?").use { update ->
            db.benchEligibility(bench) { id, eligible, _ ->
                if (eligible) {
                    update.bindString(1, id)
                    check(update.executeUpdateDelete() == 1)
                }
            }
        }
        bench.retain(db, now, complete)
        sets.retain(db, now, importSets(db) == sets.values.size)
        runs.retain(db, now, importRuns(db) == runs.values.size)
    }

    private fun importSets(db: SupportSQLiteDatabase): Int {
        if (sets.values.isEmpty()) return 0
        var matched = 0
        db.compileStatement("UPDATE set_entry SET technique_ok=?, to_failure=? WHERE id=?").use { update ->
            // Use original array positions. An incomplete session was never reviewable in v3.
            db.query(
                """SELECT s.id, w.session_key, e.original_position, s.original_position,
                          w.performed_at, s.load_thousandths, s.load_exact_text, s.reps, ${inlineText("e.recorded_name")}, e.id
                   FROM set_entry s JOIN workout_exercise e ON s.workout_exercise_id=e.id
                   JOIN workout w ON e.workout_id=w.id
                   WHERE w.status='done' AND w.from_v3=1 AND w.details_incomplete=0
                     AND e.original_position IS NOT NULL AND s.original_position IS NOT NULL""",
            ).use { c ->
                while (c.moveToNext()) {
                    val bits = storedLoad(if (c.isNull(5)) null else c.getLong(5), c.getString(6)).toBits()
                    val name = db.requiredText(c, 8, "workout_exercise", "recorded_name", c.getString(9))
                    val key = "${c.getLong(1)}/${c.getInt(2)}/${c.getInt(3)}/" +
                        "${c.getLong(4)}/$bits/${c.getInt(7)}/$name"
                    val value = sets.values[key]
                    if (value != "tested" && value != "met" && value != "excluded") continue
                    update.bindLong(1, if (value == "excluded") 0 else 1)
                    update.bindLong(2, if (value == "tested") 1 else 0)
                    update.bindString(3, c.getString(0))
                    check(update.executeUpdateDelete() == 1)
                    matched++
                }
            }
        }
        return matched
    }

    private fun importRuns(db: SupportSQLiteDatabase): Int {
        var matched = 0
        db.compileStatement(
            "UPDATE cardio_entry SET counts=?, confirmed=?, all_out=? WHERE entry_key=? AND from_v3=1",
        ).use { update ->
            for ((key, value) in runs.values) {
                val flags = value as? Set<*> ?: continue
                if (key.isBlank() || flags.isEmpty() || flags.any { it !is String || it !in runFlags }) continue
                update.bindLong(1, if ("excluded" in flags) 0 else 1)
                update.bindLong(2, if ("confirmed" in flags) 1 else 0)
                update.bindLong(3, if ("all_out" in flags) 1 else 0)
                update.bindString(4, key)
                matched += update.executeUpdateDelete()
            }
        }
        return matched
    }
}

/** Budget all six files before allocating any source array. A size change must abort the snapshot. */
internal fun readReviewFiles(context: Context): Map<String, ByteArray> {
    val directory = context.dataDir.toPath().resolve("shared_prefs")
    var remaining = MAX_REVIEW_INPUT_BYTES
    val sizes = mutableMapOf<String, Int>()
    for (name in listOf(SETS, RUNS, BENCH)) {
        for (file in listOf("$name.xml", "$name.xml.bak")) {
            val path = directory.resolve(file)
            if (Files.notExists(path)) continue
            if (!Files.isRegularFile(path)) throw IOException("Unavailable review input")
            val size = Files.size(path)
            if (size !in 0L..remaining.toLong()) throw IOException("Review snapshot exceeds memory budget")
            sizes[file] = size.toInt()
            remaining -= size.toInt()
        }
    }
    return sizes.mapValues { (file, size) ->
        val bytes = ByteArray(size)
        DataInputStream(Files.newInputStream(directory.resolve(file))).use { input ->
            input.readFully(bytes)
            if (input.read() != -1) throw IOException("Review input changed during migration")
        }
        bytes
    }
}

private class Input(
    private val name: String,
    private val main: ByteArray? = null,
    private val backup: ByteArray? = null,
) {
    private val source = backup ?: main
    private val decoded = source?.let(::readTypedMap)
    val malformed = source != null && decoded == null
    val values = decoded.orEmpty()

    fun retain(db: SupportSQLiteDatabase, now: Long, complete: Boolean) {
        // The v3 XML already preserves type, empty sets and the exact original key.
        // Save the entire suspect source, including any unrecognized choices.
        val reason = when {
            source == null -> "absent"
            malformed -> "unreadable"
            !complete -> "unmatched"
            backup != null -> "backup"
            values.isEmpty() -> "empty"
            else -> "present"
        }
        db.preserve(
            "recovery_review_inputs", name, source ?: byteArrayOf(), reason, now,
            encoding = "android-preferences-xml-v1",
        )
        if (backup != null && main != null) {
            db.preserve("recovery_review_inputs", "$name.interrupted", main, "interrupted", now)
        }
        if (source != null && (malformed || !complete)) {
            db.preserve("prefs_$name", name, source, reason, now, encoding = "android-preferences-xml-v1")
        }
    }
}

// An absent list captures the original bench occurrences. A present empty set
// selects none. An invalid list never grants credit, even to a valid-looking ID.
private fun SupportSQLiteDatabase.benchEligibility(
    bench: Input,
    visit: (id: String, eligible: Boolean, stored: Boolean) -> Unit,
): Boolean {
    val assumed = bench.values[BENCH_IDS] as? Set<*>
    val ids = assumed?.mapNotNull { (it as? String)?.toLongOrNull() }?.toSet()?.takeIf {
        it.size == assumed.size && bench.values.size == 1
    }
    val captureInitial = !bench.malformed && bench.values.isEmpty()
    val unmatched = ids.orEmpty().toMutableSet()
    query(
        """SELECT e.id, w.session_key, ${inlineText("e.recorded_name")}, e.legacy_paused_bench
           FROM workout_exercise e JOIN workout w ON w.id=e.workout_id
           WHERE w.status='done' AND w.from_v3=1""",
    ).use { cursor ->
        while (cursor.moveToNext()) {
            val id = cursor.getString(0)
            val key = cursor.getLong(1)
            val eligible = (captureInitial || ids?.contains(key) == true) &&
                isLegacyBenchName(requiredText(cursor, 2, "workout_exercise", "recorded_name", id))
            if (eligible) unmatched.remove(key)
            check(cursor.getType(3) == android.database.Cursor.FIELD_TYPE_INTEGER && cursor.getLong(3) in 0L..1L)
            visit(id, eligible, cursor.getLong(3) == 1L)
        }
    }
    return captureInitial || (ids != null && unmatched.isEmpty())
}

/** Only the frozen committed copy has a declared XML status. An interrupted file
 * may contain arbitrary bytes. Bench eligibility was fixed at import, whereas
 * set and run review choices may legitimately have changed since then. */
internal fun SupportSQLiteDatabase.verifyReviewSnapshot(name: String, bytes: ByteArray, reason: String) {
    val input = Input(name, bytes.takeUnless { reason == "absent" })
    when (reason) {
        "absent" -> check(bytes.isEmpty())
        "unreadable" -> check(input.malformed)
        "empty" -> check(!input.malformed && input.values.isEmpty())
        "present", "unmatched" -> check(input.values.isNotEmpty())
        "backup" -> check(!input.malformed)
        else -> error("Unknown review snapshot")
    }
    if (name == BENCH) {
        val complete = benchEligibility(input) { _, eligible, stored -> check(eligible == stored) }
        check(complete == (reason != "unreadable" && reason != "unmatched"))
    }
}

/** Read only Android's string and string-set encodings. Other values are retained but never applied. */
internal fun readTypedMap(bytes: ByteArray): Map<String, Any>? = try {
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
    parser.setInput(bytes.inputStream(), "UTF-8")
    parser.nextTag()
    parser.require(XmlPullParser.START_TAG, null, "map")
    buildMap {
        while (parser.nextTag() == XmlPullParser.START_TAG) {
            val key = parser.getAttributeValue(null, "name").orEmpty()
            val value = parser.readChoice()
            // Keep one invalid marker for an ambiguous key. Never choose a winner by XML order.
            put(key, if (key.isBlank() || key in this) InvalidChoice else value)
        }
        parser.require(XmlPullParser.END_TAG, null, "map")
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            require(parser.eventType == XmlPullParser.TEXT && parser.isWhitespace)
        }
    }
} catch (_: XmlPullParserException) {
    null
} catch (_: IOException) {
    null
} catch (_: IllegalArgumentException) {
    null
}

private object InvalidChoice

/** Consume one complete value, including unsupported children, so a bad type cannot hide its siblings. */
private fun XmlPullParser.readChoice(): Any {
    if (name != "set") return readStringValue() ?: InvalidChoice
    val result = mutableSetOf<String>()
    var valid = true
    while (true) {
        when (next()) {
            XmlPullParser.START_TAG -> {
                val item = readStringValue()
                if (item == null) valid = false else result.add(item)
            }
            XmlPullParser.TEXT -> if (!isWhitespace) valid = false
            XmlPullParser.END_TAG -> return if (valid) result else InvalidChoice
            XmlPullParser.END_DOCUMENT -> throw XmlPullParserException("Unclosed set")
        }
    }
}

private fun XmlPullParser.readStringValue(): String? {
    val level = depth
    var value = if (name == "string") "" else null
    while (true) {
        when (next()) {
            XmlPullParser.START_TAG -> value = null
            XmlPullParser.TEXT -> if (value != null) value = text
            XmlPullParser.END_TAG -> if (depth == level) return value
            XmlPullParser.END_DOCUMENT -> throw XmlPullParserException("Unclosed preference value")
        }
    }
}
