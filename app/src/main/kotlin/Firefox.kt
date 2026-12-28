package app.flickvpn

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import java.io.File
import java.net.Socket
import kotlin.concurrent.thread

/** Runs the Firefox VPN core: a local proxy on 10810 and its control panel on 10820. */
object FirefoxCore {
    private var process: Process? = null

    /** Calls the panel's own API; a body makes it a POST. */
    fun api(path: String, body: String? = null): String {
        val c = java.net.URL("http://127.0.0.1:10820$path").openConnection(java.net.Proxy.NO_PROXY) as java.net.HttpURLConnection
        c.connectTimeout = 5000; c.readTimeout = 20000
        if (body != null) {
            c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        check(c.responseCode in 200..299) { "Firefox VPN: open the panel and sign in (${c.responseCode})." }
        return c.inputStream.bufferedReader().readText()
    }

    fun turnOn() {
        val count = runCatching { org.json.JSONObject(api("/api/locations")).getJSONArray("locations").length() }.getOrDefault(0)
        check(count > 0) { "Sign in to your Firefox account first." }
        api("/api/power", """{"on":true}""")
    }

    fun turnOff() {
        if (process?.isAlive == true) runCatching { api("/api/power", """{"on":false}""") }
    }

    @Synchronized fun start(context: Context) {
        if (process?.isAlive != true) {
            val bin = File(context.applicationInfo.nativeLibraryDir, "libfirefox.so")
            require(bin.exists()) { "Firefox VPN is not included in this build for this processor." }
            val dir = File(context.filesDir, "firefox").apply { mkdirs() }
            // Its standard input stays open: the core stops when it closes.
            process = ProcessBuilder(bin.path, "-app", "-data-dir", dir.path)
                .redirectErrorStream(true).redirectOutput(File(dir, "core.out"))
                .apply { environment()["HOME"] = dir.path }.start()
        }
        repeat(60) {
            if (runCatching { Socket("127.0.0.1", 10820).close() }.isSuccess) return
            Thread.sleep(250)
        }
        error("Firefox VPN core did not start.")
    }
}

class PanelActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val web = WebView(this).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            fitsSystemWindows = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView, url: String) {
                    val page = intent.getStringExtra("view") ?: return
                    v.postDelayed({ v.evaluateJavascript("document.querySelector('[data-view=" + page + "].nav-item').click()", null) }, 700)
                }
            }
        }
        setContentView(web)
        thread {
            runCatching { FirefoxCore.start(this) }
                .onSuccess { runOnUiThread { web.loadUrl("http://127.0.0.1:10820/app/") } }
                .onFailure { e -> runOnUiThread { Toast.makeText(this, e.message, Toast.LENGTH_LONG).show(); finish() } }
        }
    }
}
