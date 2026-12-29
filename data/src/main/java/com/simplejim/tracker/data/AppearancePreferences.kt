package com.simplejim.tracker.data

import android.content.Context
import android.content.SharedPreferences

class AppearancePreferences(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(context.getSharedPreferences("appearance", Context.MODE_PRIVATE))

    val designKey: String? get() = preferences.all["design"] as? String
    val themeKey: String? get() = preferences.all["theme"] as? String

    fun saveDesign(key: String) {
        preferences.edit().putString("design", key).apply()
    }

    fun saveTheme(key: String) {
        preferences.edit().putString("theme", key).apply()
    }
}
