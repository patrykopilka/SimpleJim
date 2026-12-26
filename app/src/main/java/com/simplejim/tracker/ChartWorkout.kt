package com.simplejim.tracker

import java.io.Serializable

/** Timestamps locate a calendar day. IDs distinguish sessions, including backdated ones at the same time. */
internal sealed interface ChartWorkout : Serializable {
    val timestamp: Long

    data class Strength(val id: Long, override val timestamp: Long) : ChartWorkout
    data class Cardio(val id: String, override val timestamp: Long) : ChartWorkout
}
