package com.tree.slipring.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.util.Base64
import androidx.wear.tiles.TileService
import java.io.File
import org.json.JSONObject

/**
 * How one watch face wants its tiles to look: a background, a sheet of icons, and for every tile a list of things to draw.
 * All of it is made on the phone (web/tiles.js), so a new style needs no change here.
 */
class Look(private val json: JSONObject, bundle: JSONObject) {
    val name: String = json.optString("name")
    val font: String = json.optString("font")
    val num: String = json.optString("num")
    val goal = bundle.optInt("goal", 6000)
    val back: Bitmap by lazy { picture("back") }
    val icons: Bitmap by lazy { picture("icons") }
    private val cell = bundle.getInt("cell")
    private val across = bundle.getInt("across")
    private val sheet = bundle.getJSONArray("sheet").let { all -> (0 until all.length()).associateBy { all.getString(it) } }

    fun color(key: String) = Color.parseColor(json.getJSONObject("c").getString(key))

    fun items(tile: String): List<JSONObject> = json.getJSONObject("tiles").getJSONArray(tile).let { all -> List(all.length()) { all.getJSONObject(it) } }

    /** Where an icon sits on the sheet, or null for a name this sheet does not have. */
    fun icon(name: String) = sheet[name]?.let { at ->
        android.graphics.Rect(0, 0, cell, cell).apply { offset(at % across * cell, at / across * cell) }
    }

    private fun picture(key: String): Bitmap {
        val bytes = Base64.decode(json.getString(key).substringAfter(','), Base64.DEFAULT)
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }
}

/** The looks that came with the faces on this watch. The first belongs to the face that was put on last. */
object Looks {
    private const val FILE = "tiles.json"
    private const val PICK = "pick"
    @Volatile private var kept: Pair<String, Look>? = null

    private fun prefs(context: Context) = context.getSharedPreferences("tiles", Context.MODE_PRIVATE)

    private fun bundle(context: Context): JSONObject? {
        val own = File(context.filesDir, FILE)
        // Before the first face arrives, the tiles wear the one the app comes with
        return runCatching { JSONObject(if (own.exists()) own.readText() else context.assets.open(FILE).bufferedReader().use { it.readText() }) }.getOrNull()
    }

    /** Whether a face has brought its own look yet. */
    fun own(context: Context) = File(context.filesDir, FILE).exists()

    fun save(context: Context, text: String) {
        require(JSONObject(text).getJSONArray("looks").length() > 0)
        val fresh = File(context.filesDir, "$FILE.new")
        fresh.writeText(text)
        check(fresh.renameTo(File(context.filesDir, FILE)))
        prefs(context).edit().putInt(PICK, 0).putLong("at", System.currentTimeMillis()).apply()
        kept = null
        refresh(context)
    }

    fun now(context: Context): Look? {
        val at = prefs(context).getInt(PICK, 0)
        val key = "${prefs(context).getLong("at", 0)}/$at"
        kept?.let { if (it.first == key) return it.second }
        val all = bundle(context) ?: return null
        val looks = all.getJSONArray("looks")
        return Look(looks.getJSONObject(at.coerceIn(0, looks.length() - 1)), all).also { kept = key to it }
    }

    /** Which face the tiles follow. The watch does not tell apps which face was picked under Customise, so the person can. */
    fun names(context: Context): List<String> = bundle(context)?.getJSONArray("looks")?.let { all -> List(all.length()) { all.getJSONObject(it).optString("name") } } ?: emptyList()

    fun next(context: Context) {
        val count = names(context).size.coerceAtLeast(1)
        prefs(context).edit().putInt(PICK, (prefs(context).getInt(PICK, 0) + 1) % count).apply()
        refresh(context)
    }

    fun key(context: Context) = "${prefs(context).getLong("at", 0)}/${prefs(context).getInt(PICK, 0)}"

    fun refresh(context: Context, vararg only: Class<out TileService>) {
        val which = if (only.isEmpty()) ALL_TILES else only.toList()
        for (tile in which) runCatching { TileService.getUpdater(context).requestUpdate(tile) }
    }

    private val fonts = mutableMapOf<String, Typeface>()
    fun font(context: Context, name: String): Typeface = synchronized(fonts) {
        fonts.getOrPut(name) { runCatching { Typeface.createFromAsset(context.assets, "fonts/$name.ttf") }.getOrDefault(Typeface.DEFAULT) }
    }
}
