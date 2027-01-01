package com.tree.slipring.studio

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.protolayout.ResourceBuilders
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws the real tiles with Android's own graphics. The pictures land in build/tiles, to be looked at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class TilesTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val out = File("build/tiles").apply { mkdirs() }
    private fun keep(name: String, picture: Bitmap) = File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }

    private val forecast: String by lazy {
        fun <T> all(make: (Int) -> T) = (0 until 48).joinToString(",") { make(it).toString() }
        val day = java.time.LocalDateTime.now(java.time.ZoneOffset.UTC).toLocalDate().atStartOfDay()
        """{"utc_offset_seconds":0,"current":{"temperature_2m":23.6,"weather_code":2,"is_day":1},
           "hourly":{"time":[${all { "\"" + day.plusHours(it.toLong()).toString().take(16) + "\"" }}],"temperature_2m":[${all { 15 + it % 10 }}],"weather_code":[${all { listOf(0, 2, 61, 95, 45, 71)[it % 6] }}],"is_day":[${all { if (it % 24 in 6..18) 1 else 0 }}]},
           "daily":{"temperature_2m_max":[27.2,26],"temperature_2m_min":[15.8,15]}}"""
    }

    private fun fillIn() {
        shadowOf(app).grantPermissions(Manifest.permission.ACTIVITY_RECOGNITION, Vitals.HEART, Vitals.BACKGROUND)
        val today = LocalDate.now().toString()
        app.getSharedPreferences("vitals", 0).edit().putString("day", today).putFloat("steps", 6482f).putFloat("cal", 318f).putFloat("dist", 4612f).putFloat("floors", 7f)
            .putLong("hrAt", System.currentTimeMillis() - 4 * 60_000).putInt("hr", 72).putString("hrDay", today).putString("hours", "52-58,51-57,50-56,52-57,51-56,53-60,58-88,66-110,70-96,64-82,66-90,72-131").commit()
        app.getSharedPreferences("sky", 0).edit().putFloat("lat", 22.6f).putFloat("lon", 88.4f).putString("place", "Kolkata").putLong("at", System.currentTimeMillis()).putString("data", forecast).commit()
    }

    private fun <T> call(tile: MatchTile, name: String, request: Any): T {
        val method = tile.javaClass.methods.plus(MatchTile::class.java.declaredMethods).first { it.name == name && it.parameterTypes.size == 1 && it.parameterTypes[0].isInstance(request) }.apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") return (method.invoke(tile, request) as ListenableFuture<T>).get(30, TimeUnit.SECONDS)
    }

    private fun show(kind: String, tile: Class<out MatchTile>, suffix: String = ""): TileBuilders.Tile {
        val service = Robolectric.buildService(tile).create().get()
        val screen = DeviceParametersBuilders.DeviceParameters.Builder().setScreenWidthDp(225).setScreenHeightDp(225).setScreenDensity(2f).setScreenShape(DeviceParametersBuilders.SCREEN_SHAPE_ROUND).build()
        val answer: TileBuilders.Tile = call(service, "onTileRequest", RequestBuilders.TileRequest.Builder().setDeviceConfiguration(screen).build())
        val pictures: ResourceBuilders.Resources = call(service, "onTileResourcesRequest", RequestBuilders.ResourcesRequest.Builder().setVersion(answer.resourcesVersion).setDeviceConfiguration(screen).build())
        assertEquals(answer.resourcesVersion, pictures.version)
        val bytes = pictures.idToImageMapping.getValue("tile").inlineResource!!.data
        assertTrue("$kind is ${bytes.size} bytes", bytes.size in 4_000..250_000)
        keep(kind + suffix, android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        return answer
    }

    private val all = mapOf("activity" to ActivityTile::class.java, "heart" to HeartTile::class.java, "weather" to WeatherTile::class.java, "apps" to AppsTile::class.java)

    @Test fun everyTileIsDrawn() { fillIn(); for ((kind, tile) in all) show(kind, tile) }

    @Test fun withoutPermissionTheTilesAsk() {
        for ((kind, tile) in all - "apps") show(kind, tile, "-ask")
        val look = Looks.now(app)!!
        val hidden = look.items("activity").filter { it.has("on") }
        assertTrue(hidden.isNotEmpty())
        assertFalse(hidden.any { Painter.shown(it, mapOf("okSteps" to false)) })
    }

    @Test fun looksFromThePhoneReplaceTheFirstOne() {
        val first = app.assets.open("tiles.json").bufferedReader().use { it.readText() }
        Looks.save(app, first.replace("\"name\":\"Stylise\"", "\"name\":\"From the phone\""))
        assertEquals("From the phone", Looks.now(app)!!.name)
        assertEquals(listOf("From the phone"), Looks.names(app))
    }

    @Test fun everyIconTheWeatherNeedsIsOnTheSheet() {
        val look = Looks.now(app)!!
        for (code in 0..99) for (day in listOf(true, false)) assertTrue("$code", look.icon(Sky.sign(code, day)) != null)
    }
}
