package com.tree.slipring.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import org.json.JSONObject

/**
 * Draws a tile from its list, filling in the numbers. The same painter exists in web/tiles.js (drawTile) for the previews on the phone;
 * a new kind of item has to be added to both.
 */
class Painter(private val context: Context, private val look: Look) {
    private val space = 450f      // everything in the lists is measured on a 450 x 450 dial

    fun draw(tile: String, values: Map<String, Any?>, size: Int): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.scale(size / space, size / space)
        canvas.drawBitmap(look.back, null, RectF(0f, 0f, space, space), Paint(Paint.FILTER_BITMAP_FLAG))
        for (item in look.items(tile)) {
            if (item.has("g") || !shown(item, values)) continue
            when (item.getString("o")) {
                "t" -> text(canvas, item, values)
                "i" -> icon(canvas, item, values)
                "a" -> level(canvas, item, values)
                "c" -> columns(canvas, item, values)
            }
        }
        return out
    }

    private fun text(canvas: Canvas, item: JSONObject, values: Map<String, Any?>) {
        val words = fill(item.getString("v"), values)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Looks.font(context, item.getString("f"))
            textSize = item.num("s")
            textAlign = Paint.Align.CENTER
            color = Color.parseColor(item.getString("c"))
        }
        val room = item.num("w")
        val wide = paint.measureText(words)
        if (wide > room) paint.textSize *= room / wide
        item.num("glow").let { if (it > 0) paint.setShadowLayer(it / 2, 0f, 0f, look.color("accent")) }
        canvas.drawText(words, item.num("x"), item.num("y"), paint)
    }

    private fun icon(canvas: Canvas, item: JSONObject, values: Map<String, Any?>) {
        val from = look.icon(fill(item.getString("k"), values)) ?: return
        val (x, y, half) = Triple(item.num("x"), item.num("y"), item.num("s") / 2)
        canvas.drawBitmap(look.icons, from, RectF(x - half, y - half, x + half, y + half), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    /** A ring that fills up, in one piece or in segments. */
    private fun level(canvas: Canvas, item: JSONObject, values: Map<String, Any?>) {
        val full = ((values[item.getString("v")] as? Number)?.toFloat() ?: 0f).coerceIn(0f, 1f)
        val (x, y, r) = Triple(item.num("x"), item.num("y"), item.num("r"))
        val box = RectF(x - r, y - r, x + r, y + r)
        val (start, sweep) = item.num("a") to item.num("d")
        val (on, off) = Color.parseColor(item.getString("c")) to Color.parseColor(item.getString("bg"))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = item.num("w")
            strokeCap = if (item.optInt("cap") == 1) Paint.Cap.ROUND else Paint.Cap.BUTT
        }
        val count = item.optInt("n")
        if (count > 0) {
            val step = sweep / count
            for (i in 0 until count) {
                paint.color = if ((i + 0.5f) / count <= full) on else off
                canvas.drawArc(box, start + i * step + step * 0.15f, step * 0.7f, false, paint)
            }
            return
        }
        paint.color = off
        canvas.drawArc(box, start, sweep, false, paint)
        if (full <= 0f) return
        paint.color = on
        item.num("glow").let { if (it > 0) paint.setShadowLayer(it / 2, 0f, 0f, on) }
        canvas.drawArc(box, start, sweep * full, false, paint)
    }

    /** One column per hour, from the lowest to the highest value in it. */
    private fun columns(canvas: Canvas, item: JSONObject, values: Map<String, Any?>) {
        @Suppress("UNCHECKED_CAST") val hours = values[item.getString("v")] as? List<Pair<Int, Int>?> ?: return
        val known = hours.filterNotNull()
        val low = minOf(50, known.minOfOrNull { it.first } ?: 50)
        val high = maxOf(110, known.maxOfOrNull { it.second } ?: 110)
        val (x, top, tall) = Triple(item.num("x"), item.num("y"), item.num("h"))
        val step = item.num("w") / hours.size
        val floor = top + tall
        fun at(value: Int) = top + tall * (1 - (value - low).toFloat() / (high - low))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        hours.forEachIndexed { i, hour ->
            val height = if (hour == null) step * 0.3f else maxOf(step * 0.6f, at(hour.first) - at(hour.second))
            val from = if (hour == null) floor - height else minOf(at(hour.second), floor - height)
            paint.color = Color.parseColor(item.getString(if (hour == null) "bg" else "c"))
            val round = if (item.optInt("cap") == 1) step * 0.32f else 0f
            canvas.drawRoundRect(RectF(x + i * step + step * 0.18f, from, x + i * step + step * 0.82f, from + height), round, round, paint)
        }
    }

    companion object {
        private val NAME = Regex("\\{(\\w+)\\}")
        fun fill(text: String, values: Map<String, Any?>) = NAME.replace(text) { values[it.groupValues[1]]?.toString() ?: "" }

        private fun yes(value: Any?) = value == true

        /** "on" and "off" make an item depend on something, such as the permission to read steps. */
        fun shown(item: JSONObject, values: Map<String, Any?>) =
            !(item.has("on") && !yes(values[item.getString("on")])) && !(item.has("off") && yes(values[item.getString("off")]))

        fun JSONObject.num(key: String) = optDouble(key, 0.0).toFloat()
    }
}
