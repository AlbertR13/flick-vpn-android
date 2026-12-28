package app.flickvpn

import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Reads public V2Ray share links and turns them into sing-box outbounds. */
object V2ray {
    const val SOURCE = "https://raw.githubusercontent.com/barry-far/V2ray-config/main/Sub1.txt"

    class Server(val name: String, val outbound: JSONObject, var ping: Int = -1)

    private fun unb64(s: String) = String(Base64.decode(s.trim().replace('-', '+').replace('_', '/'), Base64.DEFAULT))
    private val uuid = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

    /** Downloads the list and returns the reachable servers, fastest first. */
    fun fetch(url: String): List<Server> {
        val c = java.net.URL(url).openConnection().apply { connectTimeout = 15000; readTimeout = 20000 }
        var text = c.getInputStream().bufferedReader().readText()
        if ("://" !in text) text = unb64(text)
        val all = text.lineSequence().mapNotNull { runCatching { parse(it.trim()) }.getOrNull() }.take(250).toList()
        val pool = Executors.newFixedThreadPool(24)
        try {
            pool.invokeAll(all.map { s -> Callable {
                runCatching {
                    Socket().use {
                        val start = System.nanoTime()
                        it.connect(InetSocketAddress(s.outbound.getString("server"), s.outbound.getInt("server_port")), 2500)
                        s.ping = ((System.nanoTime() - start) / 1_000_000).toInt()
                    }
                }
            } })
        } finally { pool.shutdown() }
        return all.filter { it.ping >= 0 }.sortedBy { it.ping }
    }

    private fun parse(link: String): Server? = when (link.substringBefore("://")) {
        "vmess" -> {
            val j = JSONObject(unb64(link.substringAfter("://")))
            val o = base("vmess", j.getString("add"), j.getString("port").toInt())
                .put("uuid", j.getString("id").also { require(uuid.matches(it)) })
                .put("security", "auto").put("alter_id", j.optString("aid").toIntOrNull() ?: 0)
            extras(o) { key -> when (key) {
                "type" -> j.optString("net"); "security" -> j.optString("tls"); "serviceName" -> j.optString("path")
                else -> j.optString(key) } }
            Server(j.optString("ps", "VMess"), o)
        }
        "vless", "trojan" -> {
            val u = Uri.parse(link)
            val kind = u.scheme!!
            val o = base(kind, u.host!!, u.port)
            val user = u.userInfo!!
            if (kind == "trojan") o.put("password", user)
            else {
                o.put("uuid", user.also { require(uuid.matches(it)) })
                val flow = u.getQueryParameter("flow").orEmpty()
                if (flow.isNotEmpty()) o.put("flow", flow.also { require(it == "xtls-rprx-vision") })
            }
            extras(o) { key -> u.getQueryParameter(key)
                ?: if (key == "security" && kind == "trojan") "tls" else "" }
            Server(u.fragment ?: kind, o)
        }
        "ss" -> {
            var body = link.substringAfter("://").substringBefore("#")
            require("plugin=" !in body)
            body = body.substringBefore("?").trimEnd('/')
            if ("@" !in body) body = unb64(body)
            var user = body.substringBeforeLast("@")
            if (":" !in user) user = unb64(Uri.decode(user))
            val method = user.substringBefore(":")
            require(method in listOf("aes-128-gcm", "aes-256-gcm", "chacha20-ietf-poly1305", "xchacha20-ietf-poly1305"))
            val address = body.substringAfterLast("@")
            val o = base("shadowsocks", address.substringBeforeLast(":").trim('[', ']'), address.substringAfterLast(":").toInt())
                .put("method", method).put("password", user.substringAfter(":"))
            Server(Uri.decode(link.substringAfter("#", "Shadowsocks")), o)
        }
        else -> null
    }

    private fun base(type: String, host: String, port: Int): JSONObject {
        require(host.isNotEmpty() && port in 1..65535)
        return JSONObject().put("type", type).put("tag", "proxy").put("server", host).put("server_port", port)
    }

    /** TLS, REALITY and transport options. Anything sing-box lacks throws, which skips the link. */
    private fun extras(o: JSONObject, q: (String) -> String) {
        val security = q("security")
        val host = q("host")
        if (security == "tls" || security == "reality") {
            val tls = JSONObject().put("enabled", true)
                .put("server_name", q("sni").ifEmpty { host.ifEmpty { o.getString("server") } })
            if (q("allowInsecure") == "1") tls.put("insecure", true)
            if (q("alpn").isNotEmpty()) tls.put("alpn", JSONArray(q("alpn").split(",")))
            val fp = q("fp").ifEmpty { if (security == "reality") "chrome" else "" }
            if (fp in listOf("chrome", "firefox", "safari", "ios", "android", "edge", "random"))
                tls.put("utls", JSONObject().put("enabled", true).put("fingerprint", fp))
            if (security == "reality") {
                val key = q("pbk"); val id = q("sid")
                require(key.length == 43 && id.length <= 16 && id.length % 2 == 0 && id.all { it in "0123456789abcdefABCDEF" })
                tls.put("reality", JSONObject().put("enabled", true).put("public_key", key).put("short_id", id))
            }
            o.put("tls", tls)
        }
        val path = q("path").ifEmpty { "/" }
        when (q("type")) {
            "", "tcp", "raw" -> require(q("headerType") != "http")
            "ws" -> o.put("transport", JSONObject().put("type", "ws").put("path", path.substringBefore("?ed="))
                .apply { if (host.isNotEmpty()) put("headers", JSONObject().put("Host", host)) })
            "grpc" -> o.put("transport", JSONObject().put("type", "grpc").put("service_name", q("serviceName")))
            "httpupgrade" -> o.put("transport", JSONObject().put("type", "httpupgrade").put("path", path).put("host", host))
            "h2", "http" -> o.put("transport", JSONObject().put("type", "http").put("path", path))
            else -> error("unsupported transport")
        }
    }
}
