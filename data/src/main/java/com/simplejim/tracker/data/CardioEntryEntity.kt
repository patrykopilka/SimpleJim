package com.simplejim.tracker.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.simplejim.tracker.cardio.CardioEntry
import com.simplejim.tracker.cardio.readableDetails
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@Dao
internal interface CardioRowDao {
    @Query("SELECT * FROM cardio_entry WHERE deleted_at IS NULL ORDER BY recorded_at DESC, entry_key DESC")
    suspend fun entries(): List<CardioEntryRow>

    @Query("SELECT * FROM cardio_entry WHERE entry_key = :id AND deleted_at IS NULL")
    suspend fun entry(id: String): CardioEntryRow?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entry: CardioEntryRow): Long
}

internal fun CardioEntryRow.toDomainModel() = CardioEntry(
    entryKey, recordedAt, kind, durationSeconds, distanceThousandths, distanceUnit,
    inclineThousandths, floorThousandths, levelThousandths, LocalDate.parse(localDate), zone, detailsIncomplete,
)

internal fun CardioEntry.toEntity(): CardioEntryRow {
    val zone = zoneId?.let(ZoneId::of) ?: ZoneId.systemDefault()
    return CardioEntryRow(
        id = if (runCatching { UUID.fromString(id).toString() }.getOrNull() == id) id else UUID.randomUUID().toString(),
        entryKey = id, fromV3 = false, recordedAt = recordedAt, kind = kind, durationSeconds = durationSeconds,
        distanceThousandths = distanceThousandths, distanceUnit = distanceUnit,
        inclineThousandths = inclineThousandths, floorThousandths = floorThousandths,
        levelThousandths = levelThousandths, localDate = day(zone).toString(), zone = zone.id, zoneInferred = false,
        notes = null, counts = true, confirmed = false, allOut = false, source = "manual", sourceKey = null,
        detailsIncomplete = !readableDetails(), createdAt = recordedAt, updatedAt = recordedAt, deletedAt = null,
    )
}
