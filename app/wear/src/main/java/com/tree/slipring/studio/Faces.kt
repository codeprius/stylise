package com.tree.slipring.studio

import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import androidx.wear.watchfacepush.WatchFacePushManagerFactory
import java.io.File
import org.json.JSONObject

const val SET_ACTIVE = "com.google.wear.permission.SET_PUSHED_WATCH_FACE_AS_ACTIVE"

/** Installs faces through Watch Face Push. Wear OS 6 gives each app one slot, so a new face replaces the last. */
class Faces(private val context: Context) {
    private val push = WatchFacePushManagerFactory.createWatchFacePushManager(context)
    private val prefs = context.getSharedPreferences("faces", Context.MODE_PRIVATE)

    fun maySetActive() =
        ContextCompat.checkSelfPermission(context, SET_ACTIVE) == PackageManager.PERMISSION_GRANTED

    suspend fun isShowing() =
        push.listWatchFaces().installedWatchFaceDetails.any { push.isWatchFaceActive(it.packageName) }

    suspend fun hasFace() = push.listWatchFaces().installedWatchFaceDetails.isNotEmpty()

    /** The face in this app's slot: its package, which the phone chose, and whether it is showing. */
    suspend fun now(): JSONObject {
        val face = push.listWatchFaces().installedWatchFaceDetails.firstOrNull() ?: return JSONObject()
        return JSONObject().put("pkg", face.packageName).put("active", push.isWatchFaceActive(face.packageName))
    }

    /** Returns what the phone should say. */
    suspend fun install(apk: File, token: String): String {
        val wasShowing = isShowing()
        ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY).use { file ->
            val now = push.listWatchFaces()
            if (now.remainingSlotCount > 0) push.addWatchFace(file, token)
            else push.updateWatchFace(now.installedWatchFaceDetails.first().slotId, file, token)
        }
        if (wasShowing) return "Raise your wrist to see it."     // the new face takes over by itself
        if (maySetActive() && show()) return "Raise your wrist to see it."
        return if (prefs.getBoolean("usedSetActive", false))
            "Long-press your current watch face and choose My Stylise. After that, new faces appear by themselves."
        else "Open Stylise on your watch and tap Show my face. You only need to do that once."
    }

    /** Wear OS lets an app do this once; afterwards the person picks the face themselves. */
    suspend fun show(): Boolean {
        val face = push.listWatchFaces().installedWatchFaceDetails.firstOrNull() ?: return false
        return try {
            push.setWatchFaceAsActive(face.slotId)
            prefs.edit().putBoolean("usedSetActive", true).apply()
            true
        } catch (e: Exception) {
            android.util.Log.w("SlipringStudio", "Could not make the face active", e)
            prefs.edit().putBoolean("usedSetActive", true).apply()
            false
        }
    }
}
