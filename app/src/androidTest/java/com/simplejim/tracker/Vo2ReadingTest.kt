package com.simplejim.tracker

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simplejim.tracker.standards.LifterProfile
import java.time.LocalDate
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Vo2ReadingTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val store = "reading-test-${UUID.randomUUID()}"
    private val preferences = context.getSharedPreferences(store, Context.MODE_PRIVATE)

    @After fun cleanup() {
        context.deleteSharedPreferences(store)
    }

    @Test fun savingRequiresAnAdultAndRemovingTheProfileClearsTheReading() {
        val app = object : Application() {
            init { attachBaseContext(context.applicationContext) }
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                if (name == "comparison") preferences else super.getSharedPreferences(name, mode)
        }
        val profile = LifterProfile("F", 28, "65".toBigDecimal(), "kg")
        val reading = Vo2Reading(Vo2Source.LAB, 44.375, LocalDate.now().minusDays(1))
        instrumentation.runOnMainSync {
            val models = ViewModelStore()
            fun open() = ViewModelProvider(models, SimpleJimViewModel.factory(app))[SimpleJimViewModel::class.java]
            try {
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
                val reopened = open()
                assertEquals(reading, reopened.vo2Reading)
                reopened.setLifterProfile(null)
                assertNull(reopened.vo2Reading)
                assertNull(preferences.readVo2())
            } finally {
                models.clear()
            }
        }
    }

    @Test fun invalidPreferenceValuesAreIgnored() {
        val saved = Vo2Reading(Vo2Source.WATCH, 48.25, LocalDate.now())
        preferences.edit().putVo2(saved).putString("vo2Day", "2026-02-30").apply()
        assertNull(preferences.readVo2())
        preferences.edit().putVo2(saved).putString("vo2Source", "unknown").apply()
        assertNull(preferences.readVo2())
        preferences.edit().putVo2(saved).putInt("vo2Value", 42).apply()
        assertNull(preferences.readVo2())
        for (invalid in listOf("NaN", "0x1.5p5", "4e1", "40.5.5", "41f", "42 ml")) {
            assertNull(Vo2Reading.parseValue(invalid))
        }
    }
}
