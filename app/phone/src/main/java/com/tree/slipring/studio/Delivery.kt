package com.tree.slipring.studio

import android.content.Context
import android.util.Base64
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Takes one face at a time to the watch. It belongs to the app rather than to the screen, so closing the
 * screen doesn't stop it, and it writes down how far it got for the next time the app opens.
 */
object Delivery {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** The screen that is open now, if any. */
    var listener: ((state: String, detail: String) -> Unit)? = null

    var busy = false
        private set

    private fun notes(context: Context) = context.getSharedPreferences("delivery", Context.MODE_PRIVATE)

    fun last(context: Context): String = notes(context).getString("last", "") ?: ""
    fun stage(context: Context): String = notes(context).getString("stage", "") ?: ""

    /** Hands over the tiles' looks. The Wearable data layer keeps them until the watch has them. */
    fun tiles(context: Context, json: String) {
        val app = context.applicationContext
        scope.launch { runCatching { WatchLink(app).tiles(json) }.onFailure { android.util.Log.w("SlipringStudio", "The tiles were not sent", it) } }
    }

    fun start(context: Context, apkBase64: String, id: String) {
        if (busy) return
        busy = true
        val app = context.applicationContext
        fun note(state: String) = notes(app).edit().putString("last", id).putString("stage", state).apply()
        note("packing")
        scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    File(app.cacheDir, "face.apk").apply { writeBytes(Base64.decode(apkBase64, Base64.DEFAULT)) }
                }
                val done = WatchLink(app).install(apk) { state -> note(state); listener?.invoke(state, "") }
                note("done")
                busy = false
                listener?.invoke("done", done)
            } catch (e: Exception) {
                if (e !is WatchProblem) android.util.Log.e("SlipringStudio", "Install failed", e)
                note("failed")
                busy = false
                listener?.invoke("error", if (e is WatchProblem) e.message ?: "Something went wrong." else "Something went wrong: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }
}
