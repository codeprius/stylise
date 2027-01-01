package com.tree.slipring.studio

import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/** Receives a face from the phone: first a short hello with an id and Google's token, then the file. The looks for the tiles come separately. */
class FaceReceiver : WearableListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onRequest(nodeId: String, path: String, data: ByteArray): Task<ByteArray>? {
        // Tells the phone which watch this is, such as SM-R861, so its previews match
        if (path == "/slipring/model") return Tasks.forResult(android.os.Build.MODEL.toByteArray())
        if (path == "/slipring/model/now") return now()
        if (path != "/slipring/begin") return null
        val now = System.currentTimeMillis()
        val busy = current?.let { now - it.at < if (it.open) 300_000 else 30_000 } == true     // a phone that said hello and left doesn't block the next
        if (!busy) {
            val hello = JSONObject(String(data))
            current = Incoming(hello.getString("id"), hello.getString("token"), now)
        }
        return Tasks.forResult((if (busy) "busy" else "ok").toByteArray())
    }

    /** Tells the phone which face is here and whether it is the one showing, so that the app shows the same. */
    private fun now(): Task<ByteArray> {
        val answer = TaskCompletionSource<ByteArray>()
        scope.launch {
            val now = runCatching { Faces(applicationContext).now() }.getOrDefault(JSONObject())
            answer.setResult(now.toString().toByteArray())
        }
        return answer.task
    }

    /** The tiles' looks, see Tilemail. Already on a background thread. */
    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) if (event.type == DataEvent.TYPE_CHANGED && event.dataItem.uri.path == Tilemail.PATH) {
            runCatching { Tilemail.open(applicationContext, event.dataItem) }.onFailure { android.util.Log.e("SlipringStudio", "Tile looks were not readable", it) }
        }
    }

    override fun onChannelOpened(channel: ChannelClient.Channel) {
        val job = current ?: return
        if (channel.path != "/slipring/face/${job.id}") return
        job.open = true
        scope.launch {
            val reply = JSONObject()
            val apk = File(cacheDir, "face-${job.id}.apk")
            try {
                receive(channel, apk)
                reply.put("ok", true).put("message", Faces(applicationContext).install(apk, job.token))
            } catch (e: Exception) {
                android.util.Log.e("SlipringStudio", "Install failed", e)
                reply.put("ok", false).put("message", "The watch could not install this face: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                apk.delete()
                current = null
            }
            runCatching {
                Wearable.getMessageClient(applicationContext)
                    .sendMessage(channel.nodeId, "/slipring/result/${job.id}", reply.toString().toByteArray()).await()
            }
        }
    }

    private suspend fun receive(channel: ChannelClient.Channel, into: File) {
        val client = Wearable.getChannelClient(applicationContext)
        val finished = CompletableDeferred<Int>()
        val callback = object : ChannelClient.ChannelCallback() {
            override fun onInputClosed(channel: ChannelClient.Channel, closeReason: Int, appErrorCode: Int) {
                finished.complete(closeReason)
            }
        }
        client.registerChannelCallback(channel, callback).await()
        try {
            client.receiveFile(channel, Uri.fromFile(into), false).await()
            val reason = withTimeout(230_000) { finished.await() }
            check(reason == ChannelClient.ChannelCallback.CLOSE_REASON_NORMAL) { "the transfer was interrupted" }
        } finally {
            client.unregisterChannelCallback(channel, callback)
        }
    }

    override fun onDestroy() {
        // Let a running install finish: the system may stop this service as soon as the callback returns
        if (current == null) scope.cancel()
        super.onDestroy()
    }

    private class Incoming(val id: String, val token: String, val at: Long) { @Volatile var open = false }

    private companion object {
        @Volatile var current: Incoming? = null
    }
}
