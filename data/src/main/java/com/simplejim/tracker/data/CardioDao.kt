package com.simplejim.tracker.data

import android.content.Context
import com.simplejim.tracker.cardio.CardioEntry

interface CardioDao {
    suspend fun entries(): List<CardioEntry>
    suspend fun entry(id: String): CardioEntry?
    suspend fun insert(entry: CardioEntry): Long
}

fun cardioDao(context: Context): CardioDao = WorkoutDatabase.getInstance(context).cardioDao()

internal class RoomCardioStore(private val rows: CardioRowDao) : CardioDao {
    override suspend fun entries() = rows.entries().map { it.toDomainModel() }

    override suspend fun entry(id: String) = rows.entry(id)?.toDomainModel()

    override suspend fun insert(entry: CardioEntry) = rows.insert(entry.toEntity())
}
