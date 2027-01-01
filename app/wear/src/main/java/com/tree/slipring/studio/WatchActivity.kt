package com.tree.slipring.studio

import android.content.res.ColorStateList
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A single screen in the colours of the face: says what to do next, and allows what the face and the tiles need. */
class WatchActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val faces by lazy { Faces(applicationContext) }
    private val vitals by lazy { Vitals(applicationContext) }
    private val sky by lazy { Sky(applicationContext) }
    private lateinit var back: ImageView
    private lateinit var words: TextView
    private lateinit var tilesWords: TextView
    private lateinit var showFace: Button
    private lateinit var health: Button
    private lateinit var weather: Button
    private lateinit var follow: Button

    private val faceAllowed = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted: Boolean ->
        if (granted) showFace() else words.text = "OK. Long-press your watch face to choose My Stylise yourself."
    }
    private val backgroundAllowed = registerForActivityResult(ActivityResultContracts.RequestPermission()) { healthChanged() }
    private val healthAllowed = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted: Map<String, Boolean> ->
        // Android wants to be asked about the background on its own, and only after the rest
        if (granted[Vitals.HEART] == true) backgroundAllowed.launch(Vitals.BACKGROUND) else healthChanged()
    }
    private val placeAllowed = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted: Boolean -> if (granted) findPlace() else tilesWords.text = "Without your rough location, the weather tile stays empty." }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val wide = resources.displayMetrics.widthPixels
        val edge = (wide * 0.14f).toInt()
        fun text(size: Float) = TextView(this).apply { gravity = Gravity.CENTER; textSize = size }
        fun button(label: String, press: () -> Unit) = Button(this).apply { text = label; isAllCaps = false; setOnClickListener { press() } }
        words = text(15f)
        tilesWords = text(13f)
        showFace = button("Show my face") { if (faces.maySetActive()) showFace() else faceAllowed.launch(SET_ACTIVE) }
        health = button("Allow steps and heart rate") { healthAllowed.launch(arrayOf(Vitals.STEPS, Vitals.HEART)) }
        weather = button("Allow weather") { if (sky.mayLocate) findPlace() else placeAllowed.launch(Sky.PLACE) }
        follow = button("") { Looks.next(applicationContext); dress() }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(edge, (wide * 0.2f).toInt(), edge, (wide * 0.24f).toInt())
            for (view in listOf(words, showFace, tilesWords, health, weather, follow)) addView(view, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = edge / 4 })
        }
        back = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        setContentView(FrameLayout(this).apply {
            addView(back, FrameLayout.LayoutParams(-1, -1))
            addView(ScrollView(this@WatchActivity).apply {
                isFillViewport = true
                isVerticalScrollBarEnabled = false
                isFocusableInTouchMode = true
                requestFocus()      // so that turning the bezel scrolls
                addView(column, FrameLayout.LayoutParams(-1, -2))
            }, FrameLayout.LayoutParams(-1, -1))
        })
        dress()
    }

    /** The colours, lettering and picture of the face the tiles follow. */
    private fun dress() {
        scope.launch {
            val look = withContext(Dispatchers.IO) { runCatching { Looks.now(applicationContext)?.also { it.back } }.getOrNull() } ?: return@launch
            back.setImageDrawable(BitmapDrawable(resources, look.back))
            for (view in listOf(words, tilesWords)) { view.typeface = Looks.font(this@WatchActivity, look.font); view.setTextColor(look.color("ink")) }
            val accent = look.color("accent")
            val onAccent = if (android.graphics.Color.luminance(accent) > 0.36f) 0xFF141414.toInt() else 0xFFFFFFFF.toInt()
            for (view in listOf(showFace, health, weather, follow)) {
                view.typeface = Looks.font(this@WatchActivity, look.font)
                view.setTextColor(onAccent)
                view.background = GradientDrawable().apply { cornerRadius = 1000f; color = ColorStateList.valueOf(accent) }
                view.setPadding(24, 16, 24, 16)
            }
            follow.text = "Tiles match ${look.name}"
            follow.visibility = if (Looks.names(applicationContext).size > 1) View.VISIBLE else View.GONE
        }
    }

    override fun onResume() {
        super.onResume()
        if (intent?.action == android.content.Intent.ACTION_VIEW_PERMISSION_USAGE) {
            words.text = "Stylise shows your steps and heart rate on its tiles. They stay on this watch and are never sent anywhere."
        } else scope.launch {
            val (has, showing) = runCatching { faces.hasFace() to faces.isShowing() }.getOrDefault(false to false)
            showFace.visibility = if (has && !showing) View.VISIBLE else View.GONE
            words.text = when {
                showing -> "Your face is on. Long-press it and tap Customise to switch faces or change its look."
                has -> "Your face has arrived."
                else -> "Ready. Design a face in Stylise on your phone and tap Put on watch."
            }
        }
        scope.launch { withContext(Dispatchers.IO) { runCatching { Tilemail.collect(applicationContext) } }; dress() }
        buttons()
        if (sky.mayLocate) scope.launch { sky.locate(); buttons() }
    }

    private fun buttons() {
        health.visibility = if (vitals.maySteps && vitals.mayHeart) View.GONE else View.VISIBLE
        health.text = if (vitals.maySteps) "Allow heart rate" else if (vitals.mayHeart) "Allow steps" else "Allow steps and heart rate"
        val placed = getSharedPreferences("sky", MODE_PRIVATE).contains("lat")
        weather.visibility = if (placed) View.GONE else View.VISIBLE
        tilesWords.text = if (health.visibility == View.VISIBLE || !placed) "For your tiles" else "Your tiles are ready. Swipe past your last tile and tap Add tiles."
    }

    private fun healthChanged() {
        scope.launch { vitals.listen(); Looks.refresh(applicationContext) }
        buttons()
    }

    private fun findPlace() {
        tilesWords.text = "Finding where you are"
        scope.launch {
            val found = sky.locate()
            buttons()
            if (!found) tilesWords.text = "The watch couldn’t tell where it is. Turn on Location, then try again."
        }
    }

    private fun showFace() {
        scope.launch {
            val shown = faces.show()
            showFace.visibility = View.GONE
            words.text = if (shown) "Done. Press the home button to see it." else "Long-press your watch face and choose My Stylise."
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
