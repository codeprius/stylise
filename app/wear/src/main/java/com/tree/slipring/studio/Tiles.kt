package com.tree.slipring.studio

import android.graphics.Bitmap
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull

/** A tile that is drawn as one picture in the style of the watch face, with touch areas on top. */
abstract class MatchTile(private val kind: String) : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** What the {names} in this tile's texts stand for. */
    protected abstract suspend fun values(look: Look): Map<String, Any?>

    /** One sentence for people who have the watch read to them. */
    protected abstract fun spoken(values: Map<String, Any?>): String

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> = answer {
        val screen = requestParams.deviceConfiguration
        val wide = screen.screenWidthDp.coerceAtLeast(1)
        // Looks sent before this version of the app was here are still waiting in the data layer
        if (!Looks.own(applicationContext)) withTimeoutOrNull(2_500) { runInterruptible(Dispatchers.IO) { runCatching { Tilemail.collect(applicationContext) } } }
        val look = checkNotNull(Looks.now(applicationContext)) { "No look" }
        val values = values(look)
        val size = (wide * screen.screenDensity).toInt().coerceIn(200, 480)
        val version = (Looks.key(applicationContext) + size + values.toSortedMap()).hashCode().toUInt().toString(36)
        pictures[kind] = version to encode(Painter(applicationContext, look).draw(kind, values, size))
        TileBuilders.Tile.Builder()
            .setResourcesVersion(version)
            .setFreshnessIntervalMillis(15 * 60_000L)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(look, values, wide / 450f)))
            .build()
    }

    override fun onTileResourcesRequest(requestParams: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> = answer {
        val kept = pictures[kind]
        val bytes = kept?.second ?: run {
            // The app was closed in between: draw it again
            val look = checkNotNull(Looks.now(applicationContext)) { "No look" }
            encode(Painter(applicationContext, look).draw(kind, values(look), 450))
        }
        ResourceBuilders.Resources.Builder()
            .setVersion(requestParams.version)
            .addIdToImageMapping(
                PICTURE,
                ResourceBuilders.ImageResource.Builder().setInlineResource(
                    ResourceBuilders.InlineImageResource.Builder()
                        .setData(bytes).setWidthPx(450).setHeightPx(450)
                        .setFormat(ResourceBuilders.IMAGE_FORMAT_UNDEFINED).build()
                ).build()
            ).build()
    }

    private fun layout(look: Look, values: Map<String, Any?>, unit: Float): LayoutElementBuilders.LayoutElement {
        val root = LayoutElementBuilders.Box.Builder().setWidth(expand()).setHeight(expand()).addContent(
            LayoutElementBuilders.Image.Builder().setResourceId(PICTURE).setWidth(expand()).setHeight(expand())
                .setContentScaleMode(LayoutElementBuilders.CONTENT_SCALE_MODE_FIT).build()
        )
        for (item in look.items(kind)) {
            if (!item.has("g")) continue
            val go = item.getString("go")
            val say = item.optString("say").ifEmpty { spoken(values) }
            val touch = ActionBuilders.LaunchAction.Builder().setAndroidActivity(
                ActionBuilders.AndroidActivity.Builder().setPackageName(packageName).setClassName(OpenActivity::class.java.name)
                    .addKeyToExtraMapping(OpenActivity.WHAT, ActionBuilders.stringExtra(go)).build()
            ).build()
            val spot = LayoutElementBuilders.Box.Builder()
                .setWidth(dp(item.getInt("w") * unit)).setHeight(dp(item.getInt("h") * unit))
                .setModifiers(
                    ModifiersBuilders.Modifiers.Builder()
                        .setClickable(ModifiersBuilders.Clickable.Builder().setId(go).setOnClick(touch).build())
                        .setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription(say).build())
                        .build()
                ).build()
            root.addContent(
                LayoutElementBuilders.Box.Builder().setWidth(expand()).setHeight(expand())
                    .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_LEFT)
                    .setVerticalAlignment(LayoutElementBuilders.VERTICAL_ALIGN_TOP)
                    .setModifiers(
                        ModifiersBuilders.Modifiers.Builder().setPadding(
                            ModifiersBuilders.Padding.Builder().setStart(dp(item.getInt("x") * unit)).setTop(dp(item.getInt("y") * unit)).build()
                        ).build()
                    ).addContent(spot).build()
            )
        }
        return root.build()
    }

    private fun encode(picture: Bitmap) = ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.WEBP_LOSSY, 92, it) }.toByteArray()

    private fun <T : Any> answer(make: suspend () -> T): ListenableFuture<T> = CallbackToFutureAdapter.getFuture { done ->
        scope.launch {
            try {
                done.set(make())
            } catch (e: Exception) {
                android.util.Log.e("SlipringStudio", "The $kind tile could not be drawn", e)
                done.setException(e)
            }
        }
        kind
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val PICTURE = "tile"
        val pictures = ConcurrentHashMap<String, Pair<String, ByteArray>>()
    }
}

class ActivityTile : MatchTile("activity") {
    override suspend fun values(look: Look) = Vitals(applicationContext).activity(look.goal)
    override fun spoken(values: Map<String, Any?>) =
        if (values["okSteps"] == true) "${values["steps"]} of ${values["goal"]} steps, ${values["cal"]} kilocalories, ${values["dist"]} ${values["distU"]}, ${values["floors"]} floors"
        else "Allow Stylise to show your steps"
}

class HeartTile : MatchTile("heart") {
    override suspend fun values(look: Look) = Vitals(applicationContext).heart()
    override fun spoken(values: Map<String, Any?>) =
        if (values["okHeart"] == true) "Heart rate ${values["hr"]} beats per minute${values["hrAgo"]}. ${values["hrDay"]}" else "Allow Stylise to show your heart rate"
}

class WeatherTile : MatchTile("weather") {
    override suspend fun values(look: Look) = Sky(applicationContext).values()
    override fun spoken(values: Map<String, Any?>) =
        if (values["okWx"] == true) "${values["place"]}, ${values["temp"]}, ${values["cond"]}. ${values["hilo"]}" else "Allow Stylise to show the weather"
}

class AppsTile : MatchTile("apps") {
    override suspend fun values(look: Look) = emptyMap<String, Any?>()
    override fun spoken(values: Map<String, Any?>) = "Apps"
}

val ALL_TILES: List<Class<out TileService>> = listOf(ActivityTile::class.java, HeartTile::class.java, WeatherTile::class.java, AppsTile::class.java)
