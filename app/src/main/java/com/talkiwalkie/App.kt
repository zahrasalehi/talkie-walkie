package com.talkiwalkie

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

private const val TOUR_VERSION = 3  // bump whenever new tour slides are added

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences("talki_prefs", Context.MODE_PRIVATE)

        val mode = prefs.getInt("theme_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        AppCompatDelegate.setDefaultNightMode(mode)

        // Reset tour for existing users whenever new slides are added
        val seenVersion = prefs.getInt("tour_version", 0)
        if (seenVersion < TOUR_VERSION) {
            prefs.edit()
                .putBoolean("tour_shown", false)
                .putInt("tour_version", TOUR_VERSION)
                .apply()
        }
    }
}
