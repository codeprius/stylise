package com.tree.slipring.studio

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.wearable.watchface.validator.client.DwfValidatorFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/** Something the person can understand and act on. */
class WatchProblem(message: String) : Exception(message)

/** Checks a watch face with Google's validator and hands it to the Stylise app on the watch. */
class WatchLink(private val context: Context) {
    private val messages by lazy { Wearable.getMessageClient(context) }

    private val models by lazy { context.getSharedPreferences("watches", Context.MODE_PRIVATE) }

    /** Watches that have the Stylise watch app. */
    private suspend fun ready(): Set<Node> = Wearable.getCapabilityClient(context)
        .getCapability("slipring_studio_watch", CapabilityClient.FILTER_REACHABLE).await().nodes

    /**
     * Reports the connected watch: its name straight away, then its model code (such as SM-R861) the first
     * time the watch app answers. The code is remembered, so a renamed watch is still recognised.
     */
    suspend fun identify(found: (name: String, model: String) -> Unit) {
        try {
            val (ready, all) = coroutineScope {
                val withApp = async { ready() }
                val near = async { Wearable.getNodeClient(context).connectedNodes.await() }
                // One watch with a known model needs nothing more, so its answer goes out first
                near.await().singleOrNull()?.let { only -> models.getString(only.id, null)?.let { found(only.displayName, it) } }
                withApp.await().let { it to it + near.await() }
            }
            val node = ready.firstOrNull { it.isNearby } ?: all.firstOrNull { it.isNearby } ?: all.firstOrNull()
            if (node == null) return found("", "")
            val known = models.getString(node.id, null) ?: ""
            found(node.displayName, known)
            if (known.isEmpty() && ready.any { it.id == node.id }) {
                val model = String(withTimeout(10_000) { messages.sendRequest(node.id, "/slipring/model", ByteArray(0)).await() })
                if (model.isNotBlank()) {
                    models.edit().putString(node.id, model).apply()
                    found(node.displayName, model)
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("SlipringStudio", "Could not identify the watch", e)
        }
    }

    private suspend fun findWatch(): Node {
        val ready = ready()
        ready.firstOrNull { it.isNearby }?.let { return it }
        ready.firstOrNull()?.let { return it }
        val any = Wearable.getNodeClient(context).connectedNodes.await()
        throw WatchProblem(
            if (any.isEmpty()) "No watch is connected. Check that Bluetooth is on and your watch is paired."
            else "${any.first().displayName} is connected, but Stylise isn't installed on it yet. It needs Wear OS 6."
        )
    }

    /** Watches whose Stylise app knows tiles; older versions of it don't say so. */
    private suspend fun tiled(): Set<String> = Wearable.getCapabilityClient(context)
        .getCapability("slipring_studio_tiles", CapabilityClient.FILTER_REACHABLE).await().nodes.map { it.id }.toSet()

    /** The connected watch's name, and whether the Stylise watch app is on it. */
    suspend fun app(): JSONObject = try {
        val withApp = ready()
        val node = withApp.firstOrNull { it.isNearby } ?: withApp.firstOrNull()
        val near = node ?: Wearable.getNodeClient(context).connectedNodes.await().firstOrNull()
        JSONObject().put("name", near?.displayName ?: "").put("installed", node != null).put("old", node != null && node.id !in tiled())
    } catch (e: Exception) {
        JSONObject().put("name", "").put("installed", false)
    }

    suspend fun describe(): String = try {
        "Ready for ${findWatch().displayName}"
    } catch (e: WatchProblem) {
        e.message!!
    } catch (e: Exception) {
        "Sends this face to your watch"
    }

    /** Which face the watch has and whether it is showing, or null if the watch is away or its app is older than this. */
    suspend fun now(): JSONObject? = try {
        val node = ready().let { all -> all.firstOrNull { it.isNearby } ?: all.firstOrNull() }
        node?.let { near -> JSONObject(String(withTimeout(6_000) { messages.sendRequest(near.id, "/slipring/model/now", ByteArray(0)).await() })) }
    } catch (e: Exception) {
        null
    }

    suspend fun tiles(json: String) {
        val packed = withContext(Dispatchers.IO) { ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(json.toByteArray()) } }.toByteArray() }
        val request = PutDataMapRequest.create("/slipring/tiles").apply {
            dataMap.putAsset("looks", Asset.createFromBytes(packed))
            dataMap.putLong("at", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(request).await()
    }

    /** Returns what to tell the person when it worked. */
    suspend fun install(apk: File, progress: (String) -> Unit): String {
        progress("checking")
        val (node, token) = coroutineScope {
            val near = async { findWatch() }      // both take a moment, so they run side by side
            val checked = async(Dispatchers.Default) {
                val result = DwfValidatorFactory.create().validate(apk, context.packageName)
                if (result.failures().isNotEmpty()) throw WatchProblem("Google's validator turned this face down: ${result.failures()}")
                result.validationToken()
            }
            near.await() to checked.await()
        }

        progress("sending")
        val id = UUID.randomUUID().toString().take(8)
        val answer = CompletableDeferred<JSONObject>()
        val listener = MessageClient.OnMessageReceivedListener { event ->
            if (event.path == "/slipring/result/$id") answer.complete(JSONObject(String(event.data)))
        }
        messages.addListener(listener).await()
        try {
            val hello = JSONObject().put("id", id).put("token", token).toString().toByteArray()
            val reply = withTimeout(20_000) { messages.sendRequest(node.id, "/slipring/begin", hello).await() }
            if (reply == null || String(reply) != "ok") throw WatchProblem("The watch is busy with another face. Try again in a moment.")

            val channels = Wearable.getChannelClient(context)
            withTimeout(240_000) {
                val channel = channels.openChannel(node.id, "/slipring/face/$id").await()
                channels.sendFile(channel, Uri.fromFile(apk)).await()
            }
            progress("installing")
            val result = withTimeout(120_000) { answer.await() }
            if (!result.optBoolean("ok")) throw WatchProblem(result.optString("message", "The watch could not install this face."))
            return result.optString("message")
        } catch (e: TimeoutCancellationException) {
            throw WatchProblem("The watch took too long to answer. Keep it close and awake, then try again.")
        } finally {
            messages.removeListener(listener)
        }
    }
}
