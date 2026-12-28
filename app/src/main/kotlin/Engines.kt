package app.flickvpn

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.Socket
import kotlin.concurrent.thread

/** Opera and Tor: each is a program that offers a local SOCKS5 proxy. */
object Engines {
    const val PORT = 1821
    @Volatile private var process: Process? = null
    @Volatile private var ready = false

    fun start(context: Context, name: String, onDied: () -> Unit) {
        stop()
        val libs = context.applicationInfo.nativeLibraryDir
        val dir = File(context.filesDir, name).apply { mkdirs() }
        val ui = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        val tor = name == "tor"
        val bin = File(libs, if (tor) "libtor.so" else "libopera.so")
        require(bin.exists()) { "This protocol is not included in this build for this processor." }
        val command = if (tor) listOf(bin.path, "-f", torrc(context, dir, libs).path)
            else listOf(bin.path, "-bind-address", "127.0.0.1:$PORT", "-socks-mode",
                "-country", ui.getString("opera_country", "EU")!!)
        val p = ProcessBuilder(command).directory(dir).redirectErrorStream(true)
            .apply { environment()["HOME"] = dir.path; environment()["LD_LIBRARY_PATH"] = libs }.start()
        process = p
        ready = false
        var last = ""
        thread {
            runCatching {
                p.inputStream.bufferedReader().forEachLine {
                    android.util.Log.d("Flick-$name", it)
                    last = it
                    if ("Bootstrapped 100%" in it) ready = true
                }
            }
            if (ready && process === p) onDied()
        }
        val until = System.currentTimeMillis() + if (tor) 180_000 else 45_000
        while (System.currentTimeMillis() < until && p.isAlive && process === p) {
            if (!tor && runCatching { Socket("127.0.0.1", PORT).close() }.isSuccess) ready = true
            if (ready) return
            Thread.sleep(300)
        }
        stop()
        error("Could not connect. ${last.takeLast(120)}")
    }

    private fun torrc(context: Context, dir: File, libs: String): File {
        val ui = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        val type = ui.getString("tor_bridge", "snowflake")!!
        var bridges = ui.getString("tor_custom", "")!!.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        if (bridges.isEmpty() && type != "none") {
            // The bridges that Tor Browser ships with.
            val list = JSONObject(context.assets.open("pt_config.json").bufferedReader().readText())
                .getJSONObject("bridges").getJSONArray(type)
            bridges = (0 until list.length()).map { list.getString(it) }
        }
        val lines = mutableListOf("SocksPort 127.0.0.1:$PORT", "DataDirectory ${dir.path}/data", "Log notice stdout")
        if (bridges.isNotEmpty()) {
            lines += "UseBridges 1"
            lines += "ClientTransportPlugin meek_lite,obfs4,snowflake,webtunnel exec $libs/liblyrebird.so"
            lines += bridges.map { "Bridge " + it.removePrefix("Bridge ") }
        }
        return File(dir, "torrc").apply { writeText(lines.joinToString("\n") + "\n") }
    }

    fun stop() {
        val p = process
        process = null
        p?.destroy()
    }
}
