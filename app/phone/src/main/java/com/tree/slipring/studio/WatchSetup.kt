package com.tree.slipring.studio

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val TAG = "StyliseSetup"
private const val APP = "com.tree.slipring.studio"

/** Lists the devices announcing one kind of wireless debugging service on this Wi-Fi. */
@Suppress("DEPRECATION")
private class Finder(context: Context, private val type: String) {
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val main = Handler(Looper.getMainLooper())
    private val found = LinkedHashMap<String, InetSocketAddress>()
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var busy = false
    private var on = false

    private val listener = object : NsdManager.DiscoveryListener {
        override fun onServiceFound(info: NsdServiceInfo) { main.post { queue.addLast(info); next() } }
        override fun onServiceLost(info: NsdServiceInfo) { main.post { found.remove(info.serviceName) } }
        override fun onDiscoveryStarted(type: String) = Unit
        override fun onDiscoveryStopped(type: String) = Unit
        override fun onStartDiscoveryFailed(type: String, code: Int) { on = false; Log.w(TAG, "Search failed: $code") }
        override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
    }

    /** Android looks up one address at a time. */
    private fun next() {
        if (busy) return
        val info = queue.removeFirstOrNull() ?: return
        busy = true
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, code: Int) { main.post { busy = false; next() } }
            override fun onServiceResolved(info: NsdServiceInfo) {
                main.post {
                    val host = info.host
                    // The phone can announce itself too, if its own wireless debugging is on
                    if (host != null && NetworkInterface.getByInetAddress(host) == null) found[info.serviceName] = InetSocketAddress(host, info.port)
                    busy = false
                    next()
                }
            }
        })
    }

    fun start() {
        if (on) return
        on = true
        runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }.onFailure { on = false; Log.w(TAG, "Search failed", it) }
    }

    fun stop() {
        if (on) runCatching { nsd.stopServiceDiscovery(listener) }
        on = false
    }

    fun all(): List<InetSocketAddress> = found.values.toList()
}

/**
 * Puts the Stylise watch app on the watch over Wi-Fi, using the watch's own wireless debugging.
 * The first time, the watch has to be introduced to this phone with the six-digit code it shows. After that, one tap does it all.
 */
class WatchSetup(private val context: Context, private val report: (JSONObject) -> Unit) {
    private val key by lazy { AdbKey(File(context.noBackupFilesDir, "watch.key")) }      // stays on this phone
    private val memory by lazy { context.getSharedPreferences("setup", Context.MODE_PRIVATE) }
    private val watches = Finder(context, "_adb-tls-connect._tcp")
    private val codes = Finder(context, "_adb-tls-pairing._tcp")

    private fun say(step: String, vararg more: Pair<String, Any>) =
        report(JSONObject().put("step", step).apply { more.forEach { (k, v) -> put(k, v) } })

    /** The button was pressed. */
    suspend fun start() {
        say("look")
        watches.start()
        if (memory.getBoolean("paired", false)) {
            if (installOnAny(12, null)) return
        }
        waitForCode()
    }

    /** Tries every watch on this Wi-Fi, [first] before the others. A watch that was only just introduced can need a second try. */
    private suspend fun installOnAny(rounds: Int, first: InetAddress?): Boolean {
        val tries = HashMap<InetSocketAddress, Int>()
        repeat(rounds) {
            for (at in watches.all().sortedByDescending { it.address == first }) {
                val n = tries[at] ?: 0
                if (n < 4) { tries[at] = n + 1; if (installOn(at)) return true }
            }
            delay(500)
        }
        return false
    }

    /** Shows how to introduce the watch, and says so as soon as the watch is showing a code. */
    private suspend fun waitForCode() {
        codes.start()
        var seen: Boolean? = null
        while (true) {
            val now = codes.all().isNotEmpty()
            if (now != seen) { seen = now; say("pair", "found" to now) }
            delay(400)
        }
    }

    /** The six digits are in. [address] is only needed when the watch could not be found by itself. */
    suspend fun pair(code: String, address: String) {
        val at = try {
            introduce(code, address)
        } catch (e: WatchProblem) {
            say("error", "message" to e.message.orEmpty())
            return waitForCode()
        }
        say("look")
        watches.start()
        if (!installOnAny(24, at.address)) say("port", "host" to (at.address?.hostAddress ?: at.hostString))
    }

    private suspend fun introduce(code: String, address: String): InetSocketAddress {
        say("pairing")
        val at = parse(address) ?: codes.all().lastOrNull() ?: throw WatchProblem("Your watch can’t be found on this Wi-Fi. Type the address the watch shows with the code.")
        try {
            withContext(Dispatchers.IO) { AdbPairing.pair(at, code, key) }
        } catch (e: WrongCode) {
            throw WatchProblem("That code didn’t work. On the watch, go back, tap Pair new device again and type the new code.")
        } catch (e: IOException) {
            Log.w(TAG, "Pairing failed", e)
            throw WatchProblem("The watch didn’t answer. Keep the code showing, and check that phone and watch are on the same Wi-Fi.")
        }
        memory.edit().putBoolean("paired", true).apply()
        codes.stop()
        return at
    }

    /** The watch is known but its address isn't announced, so the person reads it from the watch. */
    suspend fun connect(address: String) {
        val at = parse(address) ?: throw WatchProblem("Type the address as the watch shows it, like 192.168.1.20:41234.")
        if (!installOn(at)) throw WatchProblem("The watch at that address didn’t answer. Check the numbers on its Wireless debugging screen.")
    }

    fun stop() { watches.stop(); codes.stop() }

    private fun parse(text: String): InetSocketAddress? {
        val m = Regex("""^\s*(\d{1,3}(?:\.\d{1,3}){3})\s*:\s*(\d{2,5})\s*$""").find(text) ?: return null
        val port = m.groupValues[2].toInt()
        return if (port in 1..65535) InetSocketAddress(m.groupValues[1], port) else null
    }

    /** False if there is no watch that knows this phone at that address. */
    private suspend fun installOn(at: InetSocketAddress): Boolean = withContext(Dispatchers.IO) {
        val link = try {
            AdbLink(at, key)
        } catch (e: IOException) {
            Log.i(TAG, "Not usable: $at", e)
            return@withContext false
        }
        link.use {
            val facts = it.run("getprop ro.build.characteristics; getprop ro.build.version.sdk; getprop ro.product.model").lines().map(String::trim)
            if (facts.none { f -> "watch" in f.split(',') }) return@withContext false      // never touch a phone or TV
            val name = facts.lastOrNull().orEmpty()
            val sdk = facts.firstNotNullOfOrNull { f -> f.toIntOrNull() } ?: 0
            if (sdk in 1..35) throw WatchProblem("This watch needs Wear OS 6 first. On the watch: Settings, Software update.")

            say("copy", "name" to name, "part" to 0)
            val answer = try {
                context.assets.openFd("watch.apk").use { file ->
                    var shown = 0
                    file.createInputStream().use { apk ->
                        it.install(file.length, apk) { sent ->
                            val part = (sent * 100 / file.length).toInt()
                            if (part != shown) { shown = part; say(if (part < 100) "copy" else "finish", "name" to name, "part" to part) }
                        }
                    }
                }
            } catch (e: SocketTimeoutException) {
                throw WatchProblem("The watch stopped answering. Put it on its charger, keep it awake, then try again.")
            } catch (e: IOException) {
                Log.w(TAG, "Install failed", e)
                throw WatchProblem("The connection to the watch dropped. Keep it close and awake, then try again.")
            }
            Log.i(TAG, "Watch said: $answer")
            if (!answer.contains("Success")) throw WatchProblem(
                when {
                    "INSUFFICIENT_STORAGE" in answer -> "The watch is full. Remove an app or some music from it, then try again."
                    "UPDATE_INCOMPATIBLE" in answer -> "Another version of Stylise is on the watch. Uninstall it there, then try again."
                    "VERSION_DOWNGRADE" in answer -> "The watch already has a newer Stylise, so there is nothing to install."
                    else -> "The watch turned the app down: ${answer.take(160)}"
                }
            )
            runCatching { it.run("am start -n $APP/.WatchActivity") }      // opened once, it can receive faces
            say("done", "name" to name)
            true
        }
    }
}
