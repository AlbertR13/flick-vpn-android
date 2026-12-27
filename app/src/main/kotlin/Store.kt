package app.flickvpn

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.*
import org.json.JSONObject
import javax.crypto.spec.GCMParameterSpec

/** Saves only the session hash, encrypted with a Keystore key. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("s", Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("wb", null) as SecretKey?)?.let { return it }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("wb", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
            generateKey()
        }
    }
    private fun seal(s: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val enc = { b: ByteArray -> Base64.encodeToString(b, Base64.NO_WRAP) }
        return enc(c.iv) + ":" + enc(c.doFinal(s.toByteArray()))
    }
    private fun open(s: String): String {
        val (iv, data) = s.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(c.doFinal(data))
    }

    /** Username to session hash, one entry per saved account. */
    var accounts: Map<String, String>
        get() = runCatching {
            val j = JSONObject(open(prefs.getString("a", null)!!))
            j.keys().asSequence().associateWith { j.getString(it) }
        }.getOrDefault(emptyMap())
        private set(v) { prefs.edit().putString("a", seal(JSONObject(v).toString())).apply() }

    var active: String?
        get() = prefs.getString("u", null)?.takeIf { it in accounts } ?: accounts.keys.firstOrNull()
        set(v) { prefs.edit().putString("u", v).apply() }
    val session: String? get() = accounts[active]
    fun add(user: String, hash: String) { accounts = accounts + (user to hash); active = user }
    fun removeActive() { active?.let { accounts = accounts - it } }

    var favorites: Set<String>
        get() = prefs.getStringSet("fav", emptySet())!!.toSet()
        set(v) { prefs.edit().putStringSet("fav", v).apply() }
    /** 0: every app, 1: selected apps bypass the VPN, 2: only selected apps use it. */
    var appMode: Int
        get() = prefs.getInt("mode", 0)
        set(v) { prefs.edit().putInt("mode", v).apply() }
    var apps: Set<String>
        get() = prefs.getStringSet("apps", emptySet())!!.toSet()
        set(v) { prefs.edit().putStringSet("apps", v).apply() }
}
