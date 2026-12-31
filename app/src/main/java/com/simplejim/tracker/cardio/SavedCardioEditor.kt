package com.simplejim.tracker.cardio

import com.simplejim.tracker.data.CardioEdit
import java.time.LocalDate
import java.time.ZoneId

internal enum class CardioChangeError { Conflict, Failed, Refresh }

/** This copy never takes ownership of a live form or its retry ID. */
internal data class SavedCardioEditor(
    val original: CardioEdit,
    private val initial: CardioDraft = original.entry.toCardioDraft(),
    val draft: CardioDraft = initial,
    val date: LocalDate = requireNotNull(original.entry.localDate),
    val issues: List<CardioValidationIssue> = emptyList(),
) {
    val kind = CardioKind.valueOf(original.entry.kind)
    val state = CardioState(kind, mapOf(kind to draft), issues)
    val incomplete get() = original.entry.detailsIncomplete
    val today: LocalDate get() = LocalDate.now(ZoneId.of(original.entry.zoneId))
    val changed get() = date != original.entry.localDate || draft != initial
}
