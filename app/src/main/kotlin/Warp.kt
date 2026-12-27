// Engine settings adapted from https://github.com/armanlife/arman-vpn-client (GPL-3.0).
package app.flickvpn

import android.content.Context
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Runs the Aether engine, which offers Cloudflare WARP as a local SOCKS5 proxy. */
object Warp {
    const val PORT = 1819
    @Volatile private var process: Process? = null

    fun start(context: Context, onDied: () -> Unit) {
        stop()
        val libs = context.applicationInfo.nativeLibraryDir
        val dir = File(context.filesDir, "warp").apply { mkdirs() }
        val p = ProcessBuilder("$libs/libaether.so", "--masque", "--h2", "--bind", "127.0.0.1:$PORT")
            .directory(dir).redirectErrorStream(true).apply {
                environment().putAll(mapOf("NO_COLOR" to "1", "LD_LIBRARY_PATH" to libs, "HOME" to dir.path,
                    "AETHER_QUICK_RECONNECT" to "1", "AETHER_SCAN" to "turbo", "AETHER_MASQUE_MTU" to "1280"))
            }.start()
        process = p
        p.outputStream.close()
        val done = CountDownLatch(1)
        val ready_ = java.util.concurrent.atomic.AtomicBoolean()
        var last = ""
        thread {
            runCatching {
                p.inputStream.bufferedReader().forEachLine {
                    android.util.Log.d("FlickWARP", it)
                    last = it
                    if ("socks5 server listening" in it) { ready_.set(true); done.countDown() }
                }
            }
            done.countDown()
            if (ready_.get() && process === p) onDied()
        }
        done.await(120, TimeUnit.SECONDS)
        if (!ready_.get()) { stop(); error("WARP did not connect. ${last.takeLast(120)}") }
    }

    fun stop() {
        val p = process
        process = null
        p?.destroy()
    }
}
