package com.tree.slipring.studio

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val HOME = "https://appassets.androidplatform.net/assets/index.html"

/** Shows the studio (the files in web/) and gives it the two things a page can't do: install and share. */
class MainActivity : ComponentActivity() {
    private lateinit var web: WebView
    private lateinit var root: FrameLayout
    private lateinit var watch: WatchLink
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var chooser: ValueCallback<Array<Uri>>? = null
    private val line by lazy { CloudLine(applicationContext) }
    private val safe by lazy { Safe(applicationContext) }
    private var setupJob: Job? = null
    private val listen: (String, String) -> Unit = { state, detail -> tell(state, detail) }
    private val setup by lazy { WatchSetup(applicationContext) { state -> runOnUiThread { tell("setup", state.toString()) } } }
    private var pageReady = false
    private val waiting = mutableListOf<Pair<String, String>>()
    private val look by lazy { getSharedPreferences("look", MODE_PRIVATE) }

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        chooser?.onReceiveValue(if (uri == null) null else arrayOf(uri))
        chooser = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        watch = WatchLink(applicationContext)
        Delivery.listener = listen
        checkWatch()     // ask while the page is still loading, so the answer is there when it opens
        val assets = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.settings.blockNetworkLoads = true      // the page itself never goes online; the watch setup and CloudLine do that for it
        web.addJavascriptInterface(Bridge(), "SlipringNative")
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                assets.shouldInterceptRequest(request.url)

            // Nothing but the app's own pages ever loads here
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.host != "appassets.androidplatform.net"
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                chooser?.onReceiveValue(null)
                chooser = callback
                picker.launch(if (params.acceptTypes.any { it.startsWith("image/") }) "image/*" else "*/*")
                return true
            }
        }

        root = FrameLayout(this)
        root.addView(web, FrameLayout.LayoutParams(-1, -1))
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(root)
        if (look.contains("background")) paint(look.getInt("background", 0), look.getBoolean("dark", false))

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("window.goBack ? goBack() : false") { if (it != "true") moveTaskToBack(true) }
            }
        })
        web.loadUrl(HOME)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openSharedPicture()
    }

    override fun onResume() {
        super.onResume()
        if (pageReady) checkWatch()
    }

    override fun onDestroy() {
        if (Delivery.listener === listen) Delivery.listener = null
        scope.cancel()
        setup.stop()
        web.destroy()
        super.onDestroy()
    }

    private fun tell(state: String, detail: String = "") {
        if (pageReady) web.evaluateJavascript("onWatch(${JSONObject.quote(state)}, ${JSONObject.quote(detail)})", null)
        else waiting += state to detail
    }

    /** Colours the space around the page and the phone's own bars. */
    @Suppress("DEPRECATION")
    private fun paint(color: Int, dark: Boolean) {
        root.setBackgroundColor(color)
        web.setBackgroundColor(color)
        window.statusBarColor = color
        window.navigationBarColor = color
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    /** Finds out which watch is connected, so the previews can show that model. */
    private fun checkWatch() {
        scope.launch { watch.identify { name, model -> tell("watch", JSONObject().put("name", name).put("model", model).toString()) } }
        scope.launch { tell("status", watch.describe()) }
        scope.launch { tell("app", watch.app().toString()) }
    }

    /** One step of putting the watch app on the watch. A newer step replaces the one before it. */
    private fun setupStep(step: suspend () -> Unit) {
        setupJob?.cancel()
        setupJob = scope.launch {
            try {
                step()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("StyliseSetup", "Setup failed", e)
                val words = if (e is WatchProblem) e.message else "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
                tell("setup", JSONObject().put("step", "error").put("message", words).toString())
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun openSharedPicture() {
        if (intent?.action != Intent.ACTION_SEND) return
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return
        intent.action = null
        scope.launch {
            val data = withContext(Dispatchers.IO) {
                runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            } ?: return@launch
            val type = contentResolver.getType(uri) ?: "image/jpeg"
            val url = "data:$type;base64," + Base64.encodeToString(data, Base64.NO_WRAP)
            web.evaluateJavascript("openPicture(${JSONObject.quote(url)})", null)
        }
    }

    private inner class Bridge {
        /** The page has finished loading. */
        @JavascriptInterface
        fun ready() = runOnUiThread {
            pageReady = true
            openSharedPicture()
            waiting.forEach { (state, detail) -> tell(state, detail) }
            waiting.clear()
        }

        /** The picture's colours, so the phone's own bars match the app. */
        @JavascriptInterface
        fun theme(background: String, dark: Boolean) = runOnUiThread {
            val color = runCatching { Color.parseColor(background) }.getOrNull() ?: return@runOnUiThread
            paint(color, dark)
            look.edit().putInt("background", color).putBoolean("dark", dark).apply()
        }

        /** A finished, signed watch face made by apk.js. */
        @JavascriptInterface
        fun install(apkBase64: String, name: String) = runOnUiThread {
            Delivery.start(applicationContext, apkBase64, "")
        }

        /** The same, with the id of the file, so that both sides can tell later which one arrived. */
        @JavascriptInterface
        fun send(apkBase64: String, name: String, id: String) = runOnUiThread { Delivery.start(applicationContext, apkBase64, id) }

        /** Asks the watch which face it has. The answer goes to the page as "now". */
        @JavascriptInterface
        fun watchNow() = runOnUiThread {
            scope.launch {
                val now = watch.now() ?: JSONObject()
                tell("now", now.put("last", Delivery.last(applicationContext)).put("stage", Delivery.stage(applicationContext)).put("busy", Delivery.busy).toString())
            }
        }

        /** The install button on the first screen. */
        @JavascriptInterface
        fun setupStart() = runOnUiThread { setupStep { setup.start() } }

        /** The six digits from the watch, and its address if it wasn't found by itself. */
        @JavascriptInterface
        fun setupPair(code: String, address: String) = runOnUiThread { setupStep { setup.pair(code, address) } }

        @JavascriptInterface
        fun setupConnect(address: String) = runOnUiThread { setupStep { setup.connect(address) } }

        @JavascriptInterface
        fun setupStop() = runOnUiThread { setupJob?.cancel(); setup.stop() }

        /** One request to the account service or the database. The answer goes to onHttp with the same number. */
        @JavascriptInterface
        fun http(id: Int, method: String, address: String, body: String, bearer: String) {
            scope.launch {
                val answer = withContext(Dispatchers.IO) { runCatching { line.send(method, address, body, bearer) }.getOrElse { CloudLine.Answer(0, "") } }
                web.evaluateJavascript("onHttp($id, ${answer.status}, ${JSONObject.quote(answer.text)})", null)
            }
        }

        /** Whether this phone has Google's account sheet. */
        @JavascriptInterface
        fun googleReady(): Boolean = GoogleLine.ready()

        /** Opens the sheet. The answer goes to the page's onGoogle. */
        @JavascriptInterface
        fun google(clientId: String, nonce: String) = runOnUiThread {
            GoogleLine.ask(this@MainActivity, clientId, nonce) { web.evaluateJavascript("onGoogle(${JSONObject.quote(it.toString())})", null) }
        }

        /** The sign-in, kept locked away on this phone. */
        @JavascriptInterface
        fun secret(text: String) { runCatching { safe.write(text) }.onFailure { android.util.Log.w("Stylise", "The sign-in was not kept", it) } }

        @JavascriptInterface
        fun secretRead(): String = safe.read()

        /** How the watch's tiles should look from now on (web/tiles.js). They arrive whenever the watch is next in reach. */
        @JavascriptInterface
        fun tiles(json: String): Boolean {
            Delivery.tiles(applicationContext, json)
            return true
        }

        /** Sends a design to someone else as a small file. */
        @JavascriptInterface
        fun share(fileName: String, text: String) = runOnUiThread {
            val file = File(File(cacheDir, "shared").apply { mkdirs() }, File(fileName).name).apply { writeText(text) }
            val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.files", file)
            val send = Intent(Intent.ACTION_SEND).setType("application/octet-stream")
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, null))
        }
    }
}
