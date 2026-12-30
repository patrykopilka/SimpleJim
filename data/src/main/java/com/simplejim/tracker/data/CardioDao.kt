package com.simplejim.tracker.data

import android.content.Context
import androidx.room.withTransaction
import com.simplejim.tracker.cardio.CardioEntry

interface CardioDao {
    suspend fun entries(): List<CardioEntry>
    suspend fun entry(id: String): CardioEntry?
    suspend fun insert(entry: CardioEntry): Long
}

fun cardioDao(context: Context): CardioDao = WorkoutDatabase.getInstance(context).cardioDao()

internal class RoomCardioStore(private val database: WorkoutDatabase) : CardioDao {
    override suspend fun entries() = database.withTransaction {
        database.openHelper.writableDatabase.savedCardio()
    }

    override suspend fun entry(id: String) = database.withTransaction {
        database.openHelper.writableDatabase.savedCardio(id).singleOrNull()
    }

    override suspend fun insert(entry: CardioEntry) = database.cardioRows().insert(entry.toEntity())
}
