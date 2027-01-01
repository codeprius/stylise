package com.tree.slipring.studio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.text.format.DateFormat
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * The weather, from open-meteo.com (free, no account). It gets the place rounded to about ten kilometres and nothing else.
 * The place is noted while the app is open, so that the tile never needs to follow the person around.
 */
class Sky(private val context: Context) {
    private val store = context.getSharedPreferences("sky", Context.MODE_PRIVATE)
    val mayLocate get() = context.checkSelfPermission(PLACE) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun locate(): Boolean {
        if (!mayLocate) return false
        val manager = context.getSystemService(LocationManager::class.java)
        val from = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter { it in manager.allProviders && manager.isProviderEnabled(it) }
        var here: Location? = from.firstNotNullOfOrNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
        if (here == null) for (provider in from) {
            here = withTimeoutOrNull(12_000) { suspendCancellableCoroutine { next -> runCatching { manager.getCurrentLocation(provider, null, context.mainExecutor) { next.resume(it) } }.onFailure { next.resume(null) } } }
            if (here != null) break
        }
        val spot = here ?: return store.contains("lat")
        val lat = (spot.latitude * 10).roundToInt() / 10f
        val lon = (spot.longitude * 10).roundToInt() / 10f
        val moved = lat != store.getFloat("lat", 999f) || lon != store.getFloat("lon", 999f)
        if (moved) {
            val name = withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION") runCatching { Geocoder(context).getFromLocation(spot.latitude, spot.longitude, 1)?.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea } }.getOrNull()
            }
            store.edit().putFloat("lat", lat).putFloat("lon", lon).putString("place", name ?: "").remove("at").apply()
        }
        Looks.refresh(context, WeatherTile::class.java)
        return true
    }

    suspend fun values(): Map<String, Any?> {
        if (!store.contains("lat")) return mapOf("okWx" to false, "wxWhy" to if (mayLocate) "Tap to find where you are" else "Tap to allow it")
        val age = System.currentTimeMillis() - store.getLong("at", 0)
        if (age > 25 * 60_000) withTimeoutOrNull(7_000) { withContext(Dispatchers.IO) { runCatching { fetch() }.onFailure { android.util.Log.w("SlipringStudio", "No weather", it) } } }
        val text = store.getString("data", null)
        if (text == null || System.currentTimeMillis() - store.getLong("at", 0) > 12 * 3600_000L) return mapOf("okWx" to false, "wxWhy" to "No connection right now")
        return read(JSONObject(text))
    }

    private fun fetch() {
        val fahrenheit = Locale.getDefault().country in setOf("US", "LR", "BS", "KY", "PW", "FM", "MH")
        val url = "https://api.open-meteo.com/v1/forecast?latitude=${store.getFloat("lat", 0f)}&longitude=${store.getFloat("lon", 0f)}" +
            "&current=temperature_2m,weather_code,is_day&hourly=temperature_2m,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=2" +
            if (fahrenheit) "&temperature_unit=fahrenheit" else ""
        val line = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 5_000; readTimeout = 5_000 }
        try {
            check(line.responseCode == 200) { "The weather service answered ${line.responseCode}" }
            val text = line.inputStream.bufferedReader().use { it.readText() }
            JSONObject(text).getJSONObject("current")
            store.edit().putString("data", text).putLong("at", System.currentTimeMillis()).apply()
        } finally {
            line.disconnect()
        }
    }

    private fun read(all: JSONObject): Map<String, Any?> {
        fun degrees(value: Double) = "${value.roundToInt()}°"
        val now = all.getJSONObject("current")
        val daily = all.getJSONObject("daily")
        val hourly = all.getJSONObject("hourly")
        val times = hourly.getJSONArray("time")
        val local = java.time.Instant.now().plusSeconds(all.optLong("utc_offset_seconds")).atZone(java.time.ZoneOffset.UTC).toLocalDateTime()
        val first = (0 until times.length()).firstOrNull { LocalDateTime.parse(times.getString(it)).isAfter(local) } ?: 0
        val clock = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h a")
        val code = now.getInt("weather_code")
        val values = mutableMapOf<String, Any?>(
            "okWx" to true, "place" to store.getString("place", ""), "temp" to degrees(now.getDouble("temperature_2m")), "wx" to sign(code, now.optInt("is_day", 1) == 1), "cond" to words(code),
            "hilo" to "High ${degrees(daily.getJSONArray("temperature_2m_max").getDouble(0))}, low ${degrees(daily.getJSONArray("temperature_2m_min").getDouble(0))}"
        )
        for (k in 0..3) {
            val i = (first + k).coerceAtMost(times.length() - 1)
            values["h$k"] = LocalDateTime.parse(times.getString(i)).format(clock)
            values["x$k"] = sign(hourly.getJSONArray("weather_code").getInt(i), hourly.getJSONArray("is_day").optInt(i, 1) == 1)
            values["t$k"] = degrees(hourly.getJSONArray("temperature_2m").getDouble(i))
        }
        return values
    }

    companion object {
        const val PLACE = Manifest.permission.ACCESS_COARSE_LOCATION

        /** The service's numbers (WMO weather codes) as one of the icons of web/tiles.js. */
        fun sign(code: Int, day: Boolean) = when (code) {
            0, 1 -> if (day) "sun" else "moon"
            2 -> if (day) "partly" else "cloud"
            3 -> "cloud"
            45, 48 -> "fog"
            71, 73, 75, 77, 85, 86 -> "snow"
            95, 96, 99 -> "storm"
            else -> "rain"
        }

        fun words(code: Int) = when (code) {
            0 -> "Clear"; 1 -> "Mostly clear"; 2 -> "Partly cloudy"; 3 -> "Cloudy"; 45, 48 -> "Fog"
            51, 53, 55 -> "Drizzle"; 56, 57, 66, 67 -> "Freezing rain"; 61 -> "Light rain"; 63 -> "Rain"; 65 -> "Heavy rain"
            71 -> "Light snow"; 73 -> "Snow"; 75 -> "Heavy snow"; 77 -> "Snow grains"; 80, 81 -> "Showers"; 82 -> "Heavy showers"; 85, 86 -> "Snow showers"
            95 -> "Thunderstorm"; 96, 99 -> "Storm with hail"; else -> "Changeable"
        }
    }
}
