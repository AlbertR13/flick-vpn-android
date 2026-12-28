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
        val ui = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        val defaults = mapOf("sni" to "openai.com", "peer" to "162.159.198.2:443")
        fun pref(k: String) = ui.getString("warp_$k", defaults[k] ?: "")!!
        val h3 = pref("transport") == "h3"
        val custom = listOf("scan" to "AETHER_SCAN", "sni" to "AETHER_MASQUE_SNI", "peer" to "AETHER_PEER",
            "mtu" to "AETHER_MASQUE_MTU", "ip" to "AETHER_IP", "noize" to "AETHER_NOIZE")
            .filter { pref(it.first).isNotEmpty() && (it.first != "noize" || h3) }.associate { it.second to pref(it.first) }
        val p = ProcessBuilder("$libs/libaether.so", *(if (ui.getString("warp_mode", "") == "wg") arrayOf("--wg") else arrayOf("--masque", if (h3) "--h3" else "--h2")), "--bind", "127.0.0.1:$PORT")
            .directory(dir).redirectErrorStream(true).apply {
                environment().putAll(mapOf("NO_COLOR" to "1", "LD_LIBRARY_PATH" to libs, "HOME" to dir.path,
                    "AETHER_QUICK_RECONNECT" to "1", "AETHER_SCAN" to "turbo", "AETHER_MASQUE_MTU" to "1280"))
                environment().putAll(custom)
                if (ui.getString("warp_mode", "") == "wg") { environment()["AETHER_PROTOCOL"] = "wg"; environment().remove("AETHER_PEER") }
                FINGERPRINTS[pref("fp")]?.forEach { environment()[it.substringBefore("=")] = it.substringAfter("=") }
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

private val FINGERPRINTS = mapOf(
    "chrome" to listOf(
        "AETHER_TLS_CIPHERS=ALL:!aPSK:!ECDSA+SHA1:!3DES",
        "AETHER_TLS_GROUPS=X25519MLKEM768:X25519:P-256:P-384",
        "AETHER_TLS_SIGALGS=mldsa44:mldsa65:mldsa87:ecdsa_secp256r1_sha256:rsa_pss_rsae_sha256:rsa_pkcs1_sha256:ecdsa_secp384r1_sha384:rsa_pss_rsae_sha384:rsa_pkcs1_sha384:rsa_pss_rsae_sha512:rsa_pkcs1_sha512",
        "AETHER_TLS_CERT_COMPRESSION=brotli",
        "AETHER_TLS_ALPS=new",
        "AETHER_TLS_TRUST_ANCHORS=44947.2.1:44947.2.6:44947.2.13:44947.2.14:44947.2.15:44947.2.18:44947.2.19:44947.2.20:52580.200109.1.7:52580.200109.1.8:52580.200109.1.9:52580.200109.1.10:52580.200109.1.11:52580.200109.1.12:52580.200109.1.13:52580.200109.1.18:52580.200109.1.19:11129.9.1:11129.9.4:11129.9.5:11129.9.6:11129.9.7:11129.9.8:11129.9.10:11129.9.11:11129.9.12:11129.9.13:11129.9.15",
        "AETHER_TLS_SERVER_PADDING=6000",
        "AETHER_ENABLE_GREASE_SIGALGS=1",
        "AETHER_ENABLE_ECH_GREASE=1",
    ),
    "firefox" to listOf(
        "AETHER_TLS13_CIPHERS=TLS_AES_128_GCM_SHA256:TLS_CHACHA20_POLY1305_SHA256:TLS_AES_256_GCM_SHA384",
        "AETHER_TLS_CIPHERS=ECDHE-ECDSA-AES128-GCM-SHA256:ECDHE-RSA-AES128-GCM-SHA256:ECDHE-ECDSA-CHACHA20-POLY1305:ECDHE-RSA-CHACHA20-POLY1305:ECDHE-ECDSA-AES256-GCM-SHA384:ECDHE-RSA-AES256-GCM-SHA384:ECDHE-ECDSA-AES256-SHA:ECDHE-ECDSA-AES128-SHA:ECDHE-RSA-AES128-SHA:ECDHE-RSA-AES256-SHA:AES128-GCM-SHA256:AES256-GCM-SHA384:AES128-SHA:AES256-SHA",
        "AETHER_TLS_GROUPS=X25519MLKEM768:X25519:P-256:P-384:P-521",
        "AETHER_TLS_KEY_SHARES=X25519MLKEM768:X25519:P-256",
        "AETHER_TLS_SIGALGS=ecdsa_secp256r1_sha256:ecdsa_secp384r1_sha384:ecdsa_secp521r1_sha512:rsa_pss_rsae_sha256:rsa_pss_rsae_sha384:rsa_pss_rsae_sha512:rsa_pkcs1_sha256:rsa_pkcs1_sha384:rsa_pkcs1_sha512:ecdsa_sha1:rsa_pkcs1_sha1",
        "AETHER_TLS_CERT_COMPRESSION=zlib:brotli:zstd",
        "AETHER_DISABLE_GREASE=1",
        "AETHER_ENABLE_ECH_GREASE=1",
        "AETHER_DISABLE_SESSION_TICKET=1",
        "AETHER_DISABLE_EXTENSION_PERMUTATION=1",
    ),
)
