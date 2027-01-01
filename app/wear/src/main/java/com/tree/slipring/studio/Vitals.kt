package com.tree.slipring.studio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.icu.text.NumberFormat
import android.os.SystemClock
import android.provider.Settings
import androidx.concurrent.futures.await
import androidx.health.services.client.HealthServices
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.PassiveListenerConfig
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.withTimeout

/** Today's movement and heart rate, as the watch reports them in the background. Everything stays on the watch. */
class Vitals(private val context: Context) {
    private val store = context.getSharedPreferences("vitals", Context.MODE_PRIVATE)
    private fun has(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    val maySteps get() = has(STEPS)
    val mayHeart get() = has(HEART) && has(BACKGROUND)

    /** Asks the watch to keep this app informed. It forgets about that when it restarts, and has to be asked again when more is allowed. */
    suspend fun listen() {
        val wanted = buildSet { if (maySteps) addAll(MOVEMENT); if (mayHeart) add(DataType.HEART_RATE_BPM) }
        val state = "${Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)} ${wanted.map { it.name }.sorted()}"
        if (wanted.isEmpty() || store.getString("listening", "") == state) return
        // A tile has only seconds to answer, so a health service that stays silent must not hold it up
        try { withTimeout(2_500) {
            val client = HealthServices.getClient(context).passiveMonitoringClient
            val able = client.getCapabilitiesAsync().await().supportedDataTypesPassiveMonitoring
            val types = wanted.filter { it in able }.toSet()
            if (types.isEmpty()) return@withTimeout
            client.setPassiveListenerServiceAsync(VitalsService::class.java, PassiveListenerConfig.builder().setDataTypes(types).build()).await()
            store.edit().putString("listening", state).apply()
        } } catch (e: Exception) {
            android.util.Log.w("SlipringStudio", "The watch does not report health data yet", e)
        }
    }

    suspend fun activity(goal: Int): Map<String, Any?> {
        listen()
        val today = store.getString("day", "") == LocalDate.now().toString()
        fun of(key: String) = if (today && store.contains(key)) store.getFloat(key, 0f) else null
        val miles = Locale.getDefault().country in setOf("US", "GB", "LR")
        val steps = of("steps")
        return mapOf(
            "okSteps" to maySteps, "goal" to whole(goal), "steps" to (steps?.let { whole(it.roundToInt()) } ?: if (today) "0" else "–"), "stepsP" to (steps ?: 0f) / goal.coerceAtLeast(1),
            "cal" to (of("cal")?.let { whole(it.roundToInt()) } ?: "–"), "floors" to (of("floors")?.let { whole(it.roundToInt()) } ?: "–"),
            "dist" to (of("dist")?.let { one(it / if (miles) 1609.34f else 1000f) } ?: "–"), "distU" to if (miles) "mi" else "km"
        )
    }

    suspend fun heart(): Map<String, Any?> {
        listen()
        val at = store.getLong("hrAt", 0)
        val minutes = (System.currentTimeMillis() - at) / 60_000
        val hours = hours()
        val known = hours.filterNotNull()
        return mapOf(
            "okHeart" to mayHeart, "hr" to if (at == 0L) "–" else store.getInt("hr", 0).toString(),
            "hrAgo" to when { at == 0L -> ""; minutes < 2 -> ", just now"; minutes < 60 -> ", $minutes min ago"; minutes < 48 * 60 -> ", ${minutes / 60} h ago"; else -> ", a while ago" },
            "hrDay" to if (known.isEmpty()) "No readings yet today" else "Today ${known.minOf { it.first }} to ${known.maxOf { it.second }}", "bars" to hours
        )
    }

    /** The lowest and highest heart rate of every hour today. */
    private fun hours(): List<Pair<Int, Int>?> {
        val text = if (store.getString("hrDay", "") == LocalDate.now().toString()) store.getString("hours", "")!! else ""
        val parts = text.split(",")
        return List(24) { i -> parts.getOrNull(i)?.split("-")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }?.let { it[0] to it[1] } }
    }

    fun take(data: DataPointContainer) {
        val boot = Instant.ofEpochMilli(System.currentTimeMillis() - SystemClock.elapsedRealtime())
        val edit = store.edit()
        val today = LocalDate.now().toString()
        val day = mapOf(
            "steps" to data.getData(DataType.STEPS_DAILY).lastOrNull()?.value?.toFloat(), "cal" to data.getData(DataType.CALORIES_DAILY).lastOrNull()?.value?.toFloat(),
            "dist" to data.getData(DataType.DISTANCE_DAILY).lastOrNull()?.value?.toFloat(), "floors" to data.getData(DataType.FLOORS_DAILY).lastOrNull()?.value?.toFloat()
        ).filterValues { it != null }
        if (day.isNotEmpty()) {
            if (store.getString("day", "") != today) { edit.putString("day", today); for (key in listOf("steps", "cal", "dist", "floors")) edit.remove(key) }
            for ((key, value) in day) edit.putFloat(key, value!!)
        }
        val beats = data.getData(DataType.HEART_RATE_BPM).filter { it.value > 25 }
        if (beats.isNotEmpty()) {
            val hours = hours().toMutableList()
            for (beat in beats) {
                val time = beat.getTimeInstant(boot)
                val local = time.atZone(ZoneId.systemDefault())
                val value = beat.value.roundToInt()
                if (time.toEpochMilli() >= store.getLong("hrAt", 0)) edit.putLong("hrAt", time.toEpochMilli()).putInt("hr", value)
                if (local.toLocalDate().toString() == today) hours[local.hour] = hours[local.hour]?.let { minOf(it.first, value) to maxOf(it.second, value) } ?: (value to value)
            }
            edit.putString("hrDay", today).putString("hours", hours.joinToString(",") { if (it == null) "" else "${it.first}-${it.second}" })
        }
        edit.apply()
        if (day.isNotEmpty()) Looks.refresh(context, ActivityTile::class.java)
        if (beats.isNotEmpty()) Looks.refresh(context, HeartTile::class.java)
    }

    fun forget() = store.edit().remove("listening").apply()

    private fun whole(value: Int) = NumberFormat.getIntegerInstance().format(value.toLong())
    private fun one(value: Float) = NumberFormat.getInstance().apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }.format(value.toDouble())

    companion object {
        const val STEPS = Manifest.permission.ACTIVITY_RECOGNITION
        const val HEART = "android.permission.health.READ_HEART_RATE"
        const val BACKGROUND = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"
        private val MOVEMENT = setOf(DataType.STEPS_DAILY, DataType.CALORIES_DAILY, DataType.DISTANCE_DAILY, DataType.FLOORS_DAILY)
    }
}

class VitalsService : PassiveListenerService() {
    override fun onNewDataPointsReceived(dataPoints: DataPointContainer) = Vitals(applicationContext).take(dataPoints)
    override fun onPermissionLost() = Vitals(applicationContext).forget()
}
