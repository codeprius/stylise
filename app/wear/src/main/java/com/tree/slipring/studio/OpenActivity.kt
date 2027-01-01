package com.tree.slipring.studio

import android.content.Intent
import android.content.pm.ResolveInfo
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity

/**
 * Where every tap on a tile ends up. It is never seen: it opens the right app and is gone.
 * Watches differ in which apps they have, so each shortcut knows a few ways to get there.
 */
class OpenActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val what = intent.getStringExtra(WHAT) ?: ""
        val way = when (what) {
            "activity" -> if (Vitals(this).maySteps) "health" else return ask()
            "heart" -> if (Vitals(this).mayHeart) "pulse" else return ask()
            "weather" -> if (getSharedPreferences("sky", MODE_PRIVATE).contains("lat")) "forecast" else return ask()
            else -> what
        }
        if (!open(WAYS[way])) Toast.makeText(this, "Your watch doesn’t have an app for this", Toast.LENGTH_SHORT).show()
        finish()
    }

    /** Something has to be allowed first, and the watch app does that. */
    private fun ask() {
        startActivity(Intent(this, WatchActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    private fun open(way: Way?): Boolean {
        if (way == null) return false
        val launchers by lazy { packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0) }
        fun start(found: ResolveInfo?) = found != null && start(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(found.activityInfo.packageName, found.activityInfo.name)
        )
        // By the name on its icon, then by package, then whatever the watch itself opens for it
        for (name in way.names) if (start(launchers.firstOrNull { it.loadLabel(packageManager).toString().equals(name, ignoreCase = true) })) return true
        for (app in way.packages) if (start(launchers.firstOrNull { it.activityInfo.packageName == app })) return true
        return way.intent?.let { start(it()) } == true
    }

    private fun start(intent: Intent) = runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    private class Way(val names: List<String>, val packages: List<String> = emptyList(), val intent: (() -> Intent)? = null)

    companion object {
        const val WHAT = "what"
        private const val HEALTH = "com.samsung.android.wear.shealth"
        private fun kind(category: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category)
        private val WAYS = mapOf(
            "phone" to Way(listOf("Phone"), listOf("com.samsung.android.dialer", "com.google.android.dialer")) { Intent(Intent.ACTION_DIAL) },
            "messages" to Way(listOf("Messages"), listOf("com.samsung.android.messaging", "com.google.android.apps.messaging")) { kind(Intent.CATEGORY_APP_MESSAGING) },
            "health" to Way(listOf("Samsung Health"), listOf(HEALTH, "com.fitbit.FitbitMobile", "com.google.android.apps.fitness")),
            "pulse" to Way(listOf("Heart rate"), listOf(HEALTH, "com.fitbit.FitbitMobile", "com.google.android.apps.fitness")),
            "stress" to Way(listOf("Stress"), listOf(HEALTH)),
            "exercise" to Way(listOf("Exercise", "Workout"), listOf(HEALTH, "com.fitbit.FitbitMobile", "com.google.android.apps.fitness")),
            "sleep" to Way(listOf("Sleep"), listOf(HEALTH, "com.fitbit.FitbitMobile")),
            "alarm" to Way(listOf("Alarm", "Alarms"), listOf("com.samsung.android.watch.alarm", "com.google.android.deskclock")) { Intent(AlarmClock.ACTION_SHOW_ALARMS) },
            "timer" to Way(listOf("Timer", "Timers"), listOf("com.samsung.android.watch.timer")) { Intent(AlarmClock.ACTION_SHOW_TIMERS) },
            "stopwatch" to Way(listOf("Stopwatch"), listOf("com.samsung.android.watch.stopwatch")),
            "forecast" to Way(listOf("Weather"), listOf("com.samsung.android.watch.weather", "com.google.android.wearable.weather")) { kind(Intent.CATEGORY_APP_WEATHER) },
            "music" to Way(listOf("Music", "YouTube Music", "Spotify"), listOf("com.samsung.android.watch.music", "com.google.android.apps.youtube.music", "com.spotify.music")) { kind(Intent.CATEGORY_APP_MUSIC) },
            "calendar" to Way(listOf("Calendar"), listOf("com.samsung.android.calendar", "com.google.android.calendar")) { kind(Intent.CATEGORY_APP_CALENDAR) },
            "settings" to Way(listOf("Settings")) { Intent(Settings.ACTION_SETTINGS) },
            "maps" to Way(listOf("Maps"), listOf("com.google.android.apps.maps")) { kind(Intent.CATEGORY_APP_MAPS) },
            "gallery" to Way(listOf("Gallery", "Photos"), listOf("com.samsung.android.gallery.watch")) { kind(Intent.CATEGORY_APP_GALLERY) },
            "find" to Way(listOf("Find My Phone", "Find my phone", "Find Hub", "Find Device"))
        )
    }
}
