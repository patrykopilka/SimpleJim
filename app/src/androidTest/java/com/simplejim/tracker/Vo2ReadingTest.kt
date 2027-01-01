package com.simplejim.tracker

import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.data.ReviewFixture
import com.simplejim.tracker.data.WorkoutRepository
import com.simplejim.tracker.data.isolatedStorage
import com.simplejim.tracker.standards.LifterProfile
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Vo2ReadingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun savingRequiresAnAdultAndRemovingTheProfileClearsTheReading() = runBlocking<Unit> {
        val app = context.applicationContext as Application
        val name = "reading-test-${UUID.randomUUID()}"
        val db = isolatedStorage(context, name)
        val models = ViewModelStore()
        val factory = viewModelFactory { initializer { SimpleJimViewModel(app, WorkoutRepository(db)) } }
        fun open() = ViewModelProvider(models, factory)[SimpleJimViewModel::class.java]
        val profile = LifterProfile("F", 28, "65".toBigDecimal(), "kg")
        val reading = Vo2Reading(Vo2Source.LAB, 44.375, LocalDate.now().minusDays(1))
        try {
            db.settings.reload()
            instrumentation.runOnMainSync {
                val first = open()
                first.saveVo2Reading(reading)
                assertNull(first.vo2Reading)
                first.setLifterProfile(profile.copy(age = 17))
                first.saveVo2Reading(reading)
                assertNull(first.vo2Reading)
                first.setLifterProfile(profile)
                first.saveVo2Reading(reading.copy(day = LocalDate.now().plusDays(1)))
                assertNull(first.vo2Reading)
                first.saveVo2Reading(reading)
                models.clear()
            }
            db.settings.reload()
            instrumentation.runOnMainSync {
                val reopened = open()
                assertEquals(reading, reopened.vo2Reading)
                reopened.setLifterProfile(null)
                assertNull(reopened.vo2Reading)
            }
            db.settings.reload()
            assertNull(db.settings.values.value.vo2)
            assertNull(db.settings.values.value.profile)
        } finally {
            instrumentation.runOnMainSync { models.clear() }
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun invalidPreferenceValuesAreIgnored() = runBlocking<Unit> {
        for (invalidKey in listOf("vo2Day", "vo2Source", "vo2Value")) {
            ReviewFixture().use { fixture ->
                fixture.preference("comparison") {
                    putString("vo2Source", "WATCH")
                    putString("vo2Value", "48.25")
                    putString("vo2Day", LocalDate.now().toString())
                    when (invalidKey) {
                        "vo2Day" -> putString(invalidKey, "2026-02-30")
                        "vo2Source" -> putString(invalidKey, "unknown")
                        else -> putInt(invalidKey, 42)
                    }
                }
                val settings = fixture.open().settings
                settings.reload()
                assertNull(settings.values.value.vo2)
            }
        }
        for (invalid in listOf("NaN", "0x1.5p5", "4e1", "40.5.5", "41f", "42 ml")) {
            assertNull(Vo2Reading.parseValue(invalid))
        }
    }
}
