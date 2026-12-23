package com.simplejim.tracker.ui

import com.simplejim.tracker.scoring.StrengthLevel
import com.simplejim.tracker.scoring.strengthLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class ScoreTextTest {
    @Test
    fun roundingCannotPromoteTheDisplayedLevelOrTurnSmallRatingsIntoZero() {
        assertEquals("99.99", 99.9931.scoreText())
        assertEquals("82.3", 82.29.scoreText())
        assertEquals("<0.1", 0.01.scoreText())
        for (level in StrengthLevel.entries.drop(1)) {
            val cutoff = level.minimum
            for (value in listOf(Math.nextDown(cutoff), cutoff - 0.04, cutoff, cutoff + 0.04)) {
                assertEquals(strengthLevel(value), strengthLevel(value.scoreText().toDouble()))
            }
        }
    }
}
