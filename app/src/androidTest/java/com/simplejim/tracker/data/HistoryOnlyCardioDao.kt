package com.simplejim.tracker.data

import com.simplejim.tracker.cardio.CardioEntry

internal abstract class HistoryOnlyCardioDao : CardioDao {
    override suspend fun entry(id: String): CardioEntry? = error("Unexpected lookup")
    override suspend fun insert(entry: CardioEntry): Long = error("Unexpected save")
    override suspend fun openEdit(id: String): CardioEdit = error("Unexpected edit")
    override suspend fun saveEdit(edit: CardioEdit, replacement: CardioEntry): CardioUndo = error("Unexpected edit")
    override suspend fun delete(edit: CardioEdit): CardioUndo = error("Unexpected deletion")
    override suspend fun undo(token: CardioUndo): Unit = error("Unexpected Undo")
}
