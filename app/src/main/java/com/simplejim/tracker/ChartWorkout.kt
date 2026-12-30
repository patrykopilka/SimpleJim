package com.simplejim.tracker

import java.io.Serializable
import java.time.LocalDate

/** Keep the recorded day when navigating across zones. IDs distinguish sessions, including backdated ones at the same time. */
internal sealed interface ChartWorkout : Serializable {
    val timestamp: Long
    val localDate: LocalDate?

    data class Strength(
        val id: Long,
        override val timestamp: Long,
        override val localDate: LocalDate? = null,
    ) : ChartWorkout

    data class Cardio(
        val id: String,
        override val timestamp: Long,
        override val localDate: LocalDate? = null,
    ) : ChartWorkout
}
