package com.simplejim.tracker.data

import android.content.Context
import androidx.room.withTransaction
import com.simplejim.tracker.cardio.CardioEntry

interface CardioDao {
    suspend fun entries(): List<CardioEntry>
    suspend fun entry(id: String): CardioEntry?
    suspend fun insert(entry: CardioEntry): Long
    suspend fun openEdit(id: String): CardioEdit
    suspend fun saveEdit(edit: CardioEdit, replacement: CardioEntry): CardioUndo
    suspend fun delete(edit: CardioEdit): CardioUndo
    suspend fun undo(token: CardioUndo)
}

fun cardioDao(context: Context): CardioDao = WorkoutDatabase.getInstance(context).cardioDao()

internal class RoomCardioStore(private val database: WorkoutDatabase) : CardioDao {
    override suspend fun entries() = database.withTransaction {
        database.openHelper.writableDatabase.savedCardio()
    }

    override suspend fun entry(id: String) = database.withTransaction {
        database.openHelper.writableDatabase.savedCardio(id).singleOrNull()
    }

    override suspend fun insert(entry: CardioEntry) = database.withTransaction {
        val result = database.cardioRows().insert(entry.toEntity())
        if (result != -1L) database.openHelper.writableDatabase.markBackupPending()
        result
    }

    override suspend fun openEdit(id: String) = database.openCardioEdit(id)
    override suspend fun saveEdit(edit: CardioEdit, replacement: CardioEntry) = database.saveCardioEdit(edit, replacement)
    override suspend fun delete(edit: CardioEdit) = database.deleteCardio(edit)
    override suspend fun undo(token: CardioUndo) = database.undoCardio(token)
}
