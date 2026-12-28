package app.flickvpn

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.net.InetSocketAddress
import java.util.Locale
import android.content.res.ColorStateList
import java.net.Socket
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

private fun flag(code: String): String {
    val c = code.uppercase().let { if (it == "UK") "GB" else it }
    if (c.length != 2 || c.any { it !in 'A'..'Z' }) return "🌐"
    return c.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
}

/** Time for a verified TLS handshake in ms, or null. Our app is outside the VPN, so this is direct. */
private fun ping(host: String): Int? = runCatching {
    val start = System.nanoTime()
    Socket().use { raw ->
        raw.connect(InetSocketAddress(host, 443), 3000)
        raw.soTimeout = 3000
        val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, 443, true) as SSLSocket
        tls.startHandshake()
        check(HttpsURLConnection.getDefaultHostnameVerifier().verify(host, tls.session))
    }
    ((System.nanoTime() - start) / 1_000_000).toInt()
}.getOrNull()

private fun country(code: String) =
    Locale("", if (code.equals("UK", true)) "GB" else code).getDisplayCountry(Locale.US).ifEmpty { code }

class MainActivity : Activity() {
    private val api = WindscribeApi()
    private val io = Executors.newSingleThreadExecutor()
    private val pinger = Executors.newFixedThreadPool(12)
    private lateinit var store: Store
    private lateinit var root: LinearLayout
    private var statusText: TextView? = null
    private var statusSub: TextView? = null
    private var power: ImageView? = null
    private var sparks: Sparks? = null
    private var backdrop: Backdrop? = null
    private var usageText: TextView? = null
    private var usageBar: ProgressBar? = null
    private var usage: Pair<Long, Long>? = null // used, limit (bytes; limit <= 0 is unlimited)
    private var pill: LinearLayout? = null
    private var glow: View? = null
    private var pending: DataCenter? = null
    private var servers = listOf<DataCenter>()
    private val pings = HashMap<DataCenter, Int>() // -1 = no answer
    private var query = ""
    private var picking = false
    private var openCountry: String? = null
    private var rows = listOf<Pair<String, List<DataCenter>>>()
    private var heading: TextView? = null
    private val adapter = WheelAdapter()

    private var dark = true
    private var bg = 0; private var surface = 0; private var ink = 0; private var muted = 0
    private val green get() = Color.parseColor(if (dark) "#4CCF98" else "#1F9D6C")
    private val regular by lazy { resources.getFont(R.font.geist_regular) }
    private val semibold by lazy { resources.getFont(R.font.geist_semibold) }

    private var warp: Boolean
        get() = getSharedPreferences("ui", MODE_PRIVATE).getBoolean("warp", false)
        set(v) { getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean("warp", v).apply() }

    private var fox: Boolean
        get() = getSharedPreferences("ui", MODE_PRIVATE).getBoolean("fox", false)
        set(v) { getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean("fox", v).apply() }
    private var eng: String
        get() = getSharedPreferences("ui", MODE_PRIVATE).getString("eng", "")!!
        set(v) { getSharedPreferences("ui", MODE_PRIVATE).edit().putString("eng", v).apply() }
    private val local get() = warp || fox || eng.isNotEmpty()
    private fun startWarp() = startForegroundService(Intent(this@MainActivity, TunnelService::class.java).apply { if (eng == "v2ray") putExtra("v2", getSharedPreferences("ui", MODE_PRIVATE).getString("v2_server", null)) else if (eng.isNotEmpty()) putExtra("eng", eng) else putExtra(if (fox) "fox" else "warp", true) })

    private val wide get() = resources.configuration.screenWidthDp >= 720
    private fun focusRing() = GradientDrawable().apply {
        cornerRadius = dp(20).toFloat(); setStroke(dp(3), Color.parseColor("#FFB300"))
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Int = 20) =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun params(top: Int = 12, h: Int = -2) = LinearLayout.LayoutParams(-1, if (h > 0) dp(h) else h).apply { topMargin = dp(top) }
    private fun label(text: String, size: Float, color: Int = ink, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text; textSize = size; setPaddingRelative(dp(2), 0, dp(2), 0); setTextColor(color); typeface = if (bold) semibold else regular
        }
    private fun pillButton(text: String, onClick: () -> Unit) = label(text, 16f, bg, true).apply {
        gravity = Gravity.CENTER; background = rounded(ink, 32); isClickable = true; isFocusable = true
        setOnClickListener { onClick() }
    }
    private fun icon(glyph: String, description: String, onClick: () -> Unit) = label(glyph, 22f, muted).apply {
        gravity = Gravity.CENTER; minWidth = dp(48); minHeight = dp(48); contentDescription = description
        isFocusable = true; setOnClickListener { onClick() }
    }
    private fun field(hintText: String, type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply {
        hint = hintText; inputType = type; setTextColor(ink); setHintTextColor(muted); textSize = 16f
        typeface = regular; background = rounded(surface); setPadding(dp(20), dp(16), dp(20), dp(16))
    }
    private fun gap(weight: Float = 1f) = root.addView(View(this), LinearLayout.LayoutParams(1, 0, weight))

    override fun onCreate(b: Bundle?) {
        dark = getSharedPreferences("ui", MODE_PRIVATE).getBoolean("dark", true)
        setTheme(if (dark) android.R.style.Theme_DeviceDefault_NoActionBar else android.R.style.Theme_DeviceDefault_Light_NoActionBar)
        super.onCreate(b)
        store = Store(this)
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { old, now ->
            old?.foreground = null
            if (now !is ListView) now?.foreground = focusRing()
        }
        fun c(d: String, l: String) = Color.parseColor(if (dark) d else l)
        bg = c("#161616", "#FFFFFF"); surface = c("#242424", "#EFEFEF")
        ink = c("#F2F2F2", "#111111"); muted = c("#8A8A8A", "#808080")
        window.statusBarColor = bg
        window.navigationBarColor = bg
        if (!dark) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(8), dp(24), dp(20)) }
        setContentView(FrameLayout(this).apply { setBackgroundColor(bg); fitsSystemWindows = true; backdrop = Backdrop(context, dark).also { addView(it, -1, -1) }
            addView(root, FrameLayout.LayoutParams(minOf(resources.displayMetrics.widthPixels, dp(if (wide) 1100 else 560)), -1, Gravity.CENTER_HORIZONTAL))
            layoutDirection = if (lang() == "fa") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR })
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 2)
        showServers(); if (store.session != null) load()
    }
    override fun onResume() {
        super.onResume()
        TunnelService.listener = { s -> runOnUiThread { renderStatus(s) } }
        renderStatus(TunnelService.status)
        refreshUsage()
    }
    override fun onPause() { TunnelService.listener = null; super.onPause() }
    override fun onDestroy() { pinger.shutdownNow(); io.shutdown(); super.onDestroy() }

    private fun <T> background(work: () -> T, done: (T) -> Unit) = io.execute {
        try { val r = work(); runOnUiThread { done(r) } }
        catch (e: Exception) { runOnUiThread { Toast.makeText(this, e.message, Toast.LENGTH_LONG).show() } }
    }

    private fun showLogin() {
        root.removeAllViews()
        statusText = null; statusSub = null; power = null; pill = null; glow = null; picking = true
        gap()
        root.addView(label(tr("Sign in"), 32f, bold = true))
        root.addView(label(tr("Use your Windscribe account."), 15f, muted), params(8))
        val user = field(tr("Username"))
        val pass = field(tr("Password"), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val code = field(tr("2FA code (if you use it)"), InputType.TYPE_CLASS_NUMBER)
        root.addView(user, params(28)); root.addView(pass, params()); root.addView(code, params())
        root.addView(pillButton(tr("Sign in")) {
            val u = user.text.toString().trim()
            val p = pass.text.toString()
            val two = code.text.toString().ifEmpty { null }
            background({ api.requestAuthToken(u, p) }) { auth ->
                fun finish(view: CaptchaView?) = background({
                    api.createSession(u, p, auth.token, view?.solution, view?.trailX?.toList(), view?.trailY?.toList(), two)
                }) { stopTunnel(); forget(); store.add(u, it.authHash); showServers(); load() }
                val c = auth.captcha
                if (c == null) finish(null) else {
                    val view = CaptchaView(this, c)
                    AlertDialog.Builder(this).setTitle("Slide the piece into place").setView(view)
                        .setPositiveButton("OK") { _, _ -> finish(view) }.setNegativeButton("Cancel", null).show()
                }
            }
        }, params(20, 60))
        gap()
        root.addView(icon(tr("Cancel"), tr("Cancel")) { showServers() })
        root.addView(label(tr("Your password goes only to Windscribe."), 13f, muted))
    }

    private fun stopTunnel() = startService(Intent(this@MainActivity, TunnelService::class.java))
    private fun forget() { pending = null; servers = listOf(); pings.clear(); usage = null }

    private fun chooseAccount() {
        val names = store.accounts.keys.toList()
        AlertDialog.Builder(this).setTitle(tr("Accounts"))
            .setSingleChoiceItems(names.toTypedArray(), names.indexOf(store.active)) { d, i ->
                d.dismiss()
                if (names[i] != store.active) { stopTunnel(); forget(); store.active = names[i]; showServers(); load() }
            }
            .setPositiveButton(tr("Add account")) { _, _ -> showLogin() }.setNegativeButton(tr("Close"), null).show()
    }

    private fun chooseMode() {
        val modes = arrayOf("All apps use the VPN", "Selected apps bypass the VPN", "Only selected apps use the VPN")
        AlertDialog.Builder(this).setTitle(tr("Split tunneling"))
            .setSingleChoiceItems(modes, store.appMode) { d, i ->
                d.dismiss()
                if (i == 0) { store.appMode = 0; reconnectHint() } else chooseApps(i)
            }.show()
    }

    private fun chooseApps(mode: Int) {
        val launchable = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val found = packageManager.queryIntentActivities(launchable, 0)
            .filter { it.activityInfo.packageName != packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .sortedBy { it.first.lowercase() }
        val picked = store.apps.toMutableSet()
        AlertDialog.Builder(this).setTitle(tr("Choose apps"))
            .setMultiChoiceItems(found.map { it.first }.toTypedArray(), BooleanArray(found.size) { found[it].second in picked }) { _, i, on ->
                if (on) picked.add(found[i].second) else picked.remove(found[i].second)
            }
            .setPositiveButton(tr("Save")) { _, _ -> store.apps = picked; store.appMode = mode; reconnectHint() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun reconnectHint() {
        if (TunnelService.status == "Connected") Toast.makeText(this, "Reconnect to apply", Toast.LENGTH_LONG).show()
    }

    private fun key(dc: DataCenter) = "${dc.country}|${dc.name}"

    private fun load() = background({
        val who = store.active
        val s = api.getSession(store.session!!)
        runOnUiThread { if (who == store.active) { usage = s.used to s.max; showUsage() } }
        who to api.getServers(s).filter { s.premium || !it.proOnly }
    }) { (who, list) -> if (who == store.active) servers = list; if (picking) refresh() else renderStatus(TunnelService.status) }

    private fun showServers() {
        root.removeAllViews()
        picking = false
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        bar.addView(label("Flick VPN", 16f, muted, true), LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(icon("⚙", tr("Settings")) { showSettings() })
        root.addView(bar)

        root.addView(LinearLayout(this).apply {
            background = rounded(surface, 24); setPadding(dp(4), dp(4), dp(4), dp(4))
            val current = if (eng == "v2ray") 5 else if (eng == "opera") 3 else if (eng == "tor") 4 else if (fox) 2 else if (warp) 1 else 0
            listOf("Windscribe", "WARP", "Firefox", "Opera", "Tor", "V2Ray").forEachIndexed { i, name ->
                addView(ImageView(context).apply {
                    setImageResource(intArrayOf(R.drawable.p_windscribe, R.drawable.p_warp, R.drawable.p_firefox,
                        R.drawable.p_opera, R.drawable.p_tor, R.drawable.p_v2ray)[i])
                    if (i == 5 && (current == i || !dark)) setColorFilter(Color.parseColor("#111111"))
                    contentDescription = name; isFocusable = true
                    setPadding(dp(6), dp(9), dp(6), dp(9))
                    alpha = if (current == i) 1f else .55f
                    if (current == i) background = rounded(if (dark) Color.parseColor("#F2F2F2") else Color.WHITE, 20)
                    setOnClickListener {
                        if (current != i) {
                            stopTunnel(); warp = i == 1; fox = i == 2
                            eng = if (i == 3) "opera" else if (i == 4) "tor" else if (i == 5) "v2ray" else ""
                            showServers()
                            if (i == 0 && servers.isEmpty() && store.session != null) load()
                        }
                    }
                }, LinearLayout.LayoutParams(0, dp(48), 1f))
            }
        }, params(4))
        val center = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        statusText = label("", 34f, bold = true).apply { gravity = Gravity.CENTER }.also { center.addView(it) }
        statusSub = label("", 14f, muted).apply { gravity = Gravity.CENTER }.also { center.addView(it, params()) }
        power = ImageView(this).apply {
            setImageResource(R.drawable.connect); setPadding(dp(5), dp(5), dp(5), dp(5))
            setOnFocusChangeListener { v, has -> v.animate().scaleX(if (has) 1.1f else 1f).scaleY(if (has) 1.1f else 1f) }
            isFocusable = true
            setOnClickListener {
            if (TunnelService.status == "Connected" || TunnelService.status == "Connecting…")
                startService(Intent(this@MainActivity, TunnelService::class.java))
            else if (eng == "v2ray" && getSharedPreferences("ui", MODE_PRIVATE).getString("v2_server", null) == null) chooseV2ray()
            else if (local) {
                val ask = VpnService.prepare(this@MainActivity)
                if (ask != null) startActivityForResult(ask, 1) else startWarp()
            } else if (store.session == null) showLogin() else (pending ?: fastest() ?: servers.firstOrNull())?.let { select(it) }
        } }.also { center.addView(it, LinearLayout.LayoutParams(dp(148), dp(148)).apply { topMargin = dp(40) }) }
        glow = center
        root.addView(center, LinearLayout.LayoutParams(-1, 0, 1f))

        pill = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = rounded(surface, 24); setPadding(dp(20), dp(20), dp(20), dp(20))
            isFocusable = true; setOnClickListener { if (store.session == null) showLogin() else { openCountry = null; showPicker() } }
            addView(label("▶", 13f)); addView(label("", 22f).apply { setPadding(dp(14), 0, dp(12), 0) })
            addView(label("", 17f, bold = true), LinearLayout.LayoutParams(0, -2, 1f)); addView(label("", 14f, green))
        }
        usageText = label("", 13f, muted).also { root.addView(it, params(0)) }
        usageBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progressTintList = ColorStateList.valueOf(green)
        }.also { root.addView(it, params(4)) }
        root.addView(pill, params(12))
        showUsage()
        // Order: connect button, server, status.
        center.removeAllViews()
        center.addView(FrameLayout(this).apply {
            sparks = Sparks(context, green).also { addView(it, -1, -1) }
            addView(power, FrameLayout.LayoutParams(dp(160), dp(160), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(240), dp(240)))
        center.addView(statusText, params(24))
        center.addView(statusSub, params(4))
        if (local) for (v in listOfNotNull(pill, usageText, usageBar)) v.visibility = View.GONE
        if (fox) root.addView(label("▶  " + tr("Choose server"), 17f, ink, true).apply {
            background = rounded(surface, 24); setPadding(dp(20), dp(22), dp(20), dp(22)); isFocusable = true
            setOnClickListener { chooseFoxServer() }
        }, params(12))
        if (eng == "v2ray") root.addView(label("▶  " + getSharedPreferences("ui", MODE_PRIVATE).getString("v2_name", tr("Choose server")), 16f, ink, true).apply {
            background = rounded(surface, 24); setPadding(dp(20), dp(22), dp(20), dp(22)); isFocusable = true; maxLines = 1
            setOnClickListener { chooseV2ray() }
        }, params(12))
        if (wide) {
            val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
            val others = (0 until root.childCount).map { root.getChildAt(it) }.drop(1).filter { it !== center }
            for (v in others) { root.removeView(v); side.addView(v, v.layoutParams) }
            root.removeView(center)
            root.addView(LinearLayout(this).apply {
                addView(center, LinearLayout.LayoutParams(0, -1, 1f))
                addView(side, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = dp(32) })
            }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        renderStatus(TunnelService.status)
        renderStatus(TunnelService.status)
    }

    private val tv get() = packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)

    private fun ask(title: String, hints: List<Pair<String, Int>>, done: (List<String>) -> Unit) {
        val inputs = hints.map { (h, type) -> EditText(this).apply { hint = h; inputType = type } }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), 0, dp(20), 0) }
        inputs.forEach { box.addView(it) }
        AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton("OK") { _, _ -> done(inputs.map { it.text.toString().trim() }) }
            .setNegativeButton(tr("Cancel"), null).show()
    }

    private val secret = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

    private fun foxSignIn() = ask("Firefox", listOf(
        "Email" to (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS), tr("Password") to secret)) { v ->
        val body = org.json.JSONObject().put("email", v[0]).put("password", v[1]).toString()
        background({ FirefoxCore.start(this); org.json.JSONObject(FirefoxCore.api("/api/signin", body)) }) { foxStep(it, "") }
    }

    /** Follows one sign-in until it is done, asking for whatever Mozilla wants next. */
    private fun foxStep(view: org.json.JSONObject, asked: String) {
        if (isDestroyed) return
        val step = view.optString("step")
        val id = view.optString("id")
        val message = view.optString("error").ifEmpty { view.optString("message") }
        fun poll(last: String) = root.postDelayed({
            background({ org.json.JSONObject(FirefoxCore.api("/api/signin/$id")) }) { foxStep(it, last) }
        }, 1500)
        when {
            step == "done" -> Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            step == "failed" || step == "cancelled" || step == "need_captcha" ->
                AlertDialog.Builder(this).setMessage(message).setPositiveButton("OK", null).show()
            step == "need_email_link" -> { if (asked != step) Toast.makeText(this, message, Toast.LENGTH_LONG).show(); poll(step) }
            step.startsWith("need_") && asked != step + message -> ask(message, listOf("" to
                if (step == "need_password") secret else InputType.TYPE_CLASS_TEXT)) { v ->
                background({ FirefoxCore.api("/api/signin/$id", org.json.JSONObject().put("value", v[0]).toString()) }) { poll(step + message) }
            }
            else -> poll(asked)
        }
    }

    private fun foxList() = background({
        FirefoxCore.start(this)
        val a = org.json.JSONObject(FirefoxCore.api("/api/locations")).getJSONArray("locations")
        (0 until a.length()).map { a.getJSONObject(it) }
    }) { list ->
        if (list.isEmpty()) foxSignIn()
        else AlertDialog.Builder(this).setTitle(tr("Servers"))
            .setItems(list.map { flag(it.getString("code")) + "  " + it.getString("name") }.toTypedArray()) { _, i ->
                background({ FirefoxCore.api("/api/location", org.json.JSONObject().put("country", list[i].getString("code")).toString()) }) {}
            }.show()
    }

    private fun openPanel(view: String) = startActivity(Intent(this, PanelActivity::class.java).putExtra("view", view))

    private fun chooseFoxServer() {
        if (tv) { foxList(); return }
        Toast.makeText(this, tr("Loading servers…"), Toast.LENGTH_SHORT).show()
        background({
            FirefoxCore.start(this)
            runCatching { org.json.JSONObject(FirefoxCore.api("/api/locations")).getJSONArray("locations").length() }.getOrDefault(0)
        }) { count ->
            if (count > 0) openPanel("locations")
            else AlertDialog.Builder(this).setMessage(tr("Sign in to your account first."))
                .setPositiveButton("OK") { _, _ -> openPanel("accounts") }.show()
        }
    }

    private fun chooseV2ray() {
        Toast.makeText(this, tr("Testing servers…"), Toast.LENGTH_LONG).show()
        val ui = getSharedPreferences("ui", MODE_PRIVATE)
        background({ V2ray.fetch(ui.getString("v2_url", "")!!.ifEmpty { V2ray.SOURCE }) }) { list ->
            if (list.isEmpty()) { Toast.makeText(this, tr("No server answered."), Toast.LENGTH_LONG).show(); return@background }
            val names = list.map { "${it.ping} ms  ·  ${it.name.take(40)}" }
            AlertDialog.Builder(this).setTitle(tr("Servers")).setItems(names.toTypedArray()) { _, i ->
                stopTunnel()
                ui.edit().putString("v2_server", list[i].outbound.toString()).putString("v2_name", names[i]).apply()
                if (eng == "v2ray") showServers()
            }.show()
        }
    }

    private fun city(dc: DataCenter) = dc.name.substringAfter(": ")

    private fun showSettings() {
        root.removeAllViews()
        statusText = null; statusSub = null; power = null; pill = null; glow = null; picking = true; openCountry = null
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        bar.addView(icon("‹", tr("Back")) { showServers() })
        bar.addView(label(tr("Settings"), 20f, bold = true))
        root.addView(bar)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val ui = getSharedPreferences("ui", MODE_PRIVATE)
        fun section(name: String) = list.addView(label(name, 13f, green, true), params(20))
        fun item(name: String, value: String, onClick: () -> Unit) = list.addView(LinearLayout(this).apply {
            background = rounded(surface, 18); setPadding(dp(18), dp(16), dp(18), dp(16)); isFocusable = true
            addView(label(name, 15f).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START }, LinearLayout.LayoutParams(0, -2, 1f)); addView(label(value, 14f, muted))
            setOnClickListener { onClick() }
        }, params(8))
        fun choice(name: String, key: String, values: List<String>, names: List<String>) {
            val now = values.indexOf(ui.getString(key, values[0])).coerceAtLeast(0)
            item(name, names[now]) {
                AlertDialog.Builder(this).setTitle(name).setSingleChoiceItems(names.toTypedArray(), now) { d, i ->
                    d.dismiss(); ui.edit().putString(key, values[i]).apply()
                    if (key == "lang") recreate() else showSettings()
                }.show()
            }
        }
        fun text(name: String, key: String, def: String) = item(name, ui.getString(key, def)!!.ifEmpty { tr("Auto") }) {
            val input = EditText(this).apply { setText(ui.getString(key, def)); setSingleLine() }
            AlertDialog.Builder(this).setTitle(name).setView(input)
                .setPositiveButton("OK") { _, _ -> ui.edit().putString(key, input.text.toString().trim()).apply(); showSettings() }.show()
        }
        section("Windscribe")
        item(tr("Accounts"), store.active ?: tr("Sign in")) { if (store.session == null) showLogin() else chooseAccount() }
        if (store.session != null) item(tr("Sign out"), "") { signOut() }
        section("WARP")
        choice("Aether", "warp_mode", listOf("", "wg"), listOf("MASQUE", "WireGuard"))
        text("SNI", "warp_sni", "openai.com")
        choice(tr("Suggested names"), "warp_sni", listOf("openai.com", "android.chat.openai.com", "chatgpt.com", "grok.com", "nodejs.org", "hubspot.com"),
            listOf("openai.com", "android.chat.openai.com", "chatgpt.com", "grok.com", "nodejs.org", "hubspot.com"))
        text("Endpoint", "warp_peer", "162.159.198.2:443")
        choice("Transport", "warp_transport", listOf("", "h3"), listOf("HTTP/2", "HTTP/3"))
        choice("Obfuscation profile (HTTP/3)", "warp_noize", listOf("", "off", "light", "balanced", "gfw", "aggressive"),
            listOf("Firewall", "Off", "Light", "Balanced", "GFW", "Aggressive"))
        choice("Scan mode", "warp_scan", listOf("", "balanced", "thorough", "verified", "ironclad"),
            listOf("Turbo", "Balanced", "Thorough", "Verified", "Ironclad"))
        choice("TLS fingerprint", "warp_fp", listOf("", "chrome", "firefox"), listOf("Default", "Chrome", "Firefox"))
        choice("IP", "warp_ip", listOf("", "v4", "v6"), listOf(tr("Auto"), "IPv4", "IPv6"))
        text("MTU", "warp_mtu", "1280")
        section("Firefox")
        item(tr("Firefox account and servers"), "›") { if (tv) foxSignIn() else startActivity(Intent(this, PanelActivity::class.java)) }
        section("Opera")
        choice(tr("Region"), "opera_country", listOf("EU", "AS", "AM"), listOf("Europe", "Asia", "Americas"))
        section("Tor")
        choice(tr("Bridge"), "tor_bridge", listOf("snowflake", "obfs4", "meek-azure", "none"),
            listOf("Snowflake", "obfs4", "Meek", tr("None")))
        text(tr("Custom bridges (split with ;)"), "tor_custom", "")
        section("V2Ray")
        text(tr("Subscription link"), "v2_url", "")
        section(tr("App"))
        item(tr("Split tunneling"), "") { chooseMode() }
        choice(tr("Language"), "lang", listOf("", "en", "fa", "tr", "ru", "zh"), listOf(tr("Auto"), "English", "فارسی", "Türkçe", "Русский", "中文"))
        item(tr("Theme"), tr(if (dark) "Dark" else "Light")) { ui.edit().putBoolean("dark", !dark).apply(); recreate() }
        section(tr("About"))
        item(tr("Project on GitHub"), "↗") { openLink("https://github.com/AlbertR13/flick-vpn-android") }
        item(tr("Get updates"), packageManager.getPackageInfo(packageName, 0).versionName ?: "") { openLink("https://github.com/AlbertR13/flick-vpn-android/releases/latest") }
    }

    private fun openLink(url: String) = try {
        startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
    } catch (e: android.content.ActivityNotFoundException) {
        Toast.makeText(this, url, Toast.LENGTH_LONG).show()
    }

    private fun showPicker() {
        root.removeAllViews()
        picking = true; query = ""; statusText = null; statusSub = null; power = null; pill = null; glow = null
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        bar.addView(icon("‹", "Back") { back() })
        heading = label("", 16f, muted).also { bar.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        bar.addView(icon("↻", "Ping all servers") { pingAll() })
        root.addView(bar)
        val search = field(tr("Type to find a country or city"))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { query = s.toString().trim(); refresh() }
            override fun afterTextChanged(s: Editable?) {}
        })
        root.addView(search, params(4))
        val wheel = Wheel(this, surface, muted, ink).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR; selector = focusRing(); setDrawSelectorOnTop(true); adapter = this@MainActivity.adapter }
        wheel.setOnItemClickListener { _, _, i, _ ->
            val (name, list) = rows[i - wheel.headerViewsCount]
            if (openCountry == null && query.isEmpty() && !name.startsWith("★")) { openCountry = name; refresh(); wheel.setSelection(0) }
            else select(list.first())
        }
        wheel.setOnItemLongClickListener { _, _, i, _ ->
            val row = rows.getOrNull(i - wheel.headerViewsCount)
            if (row != null && (openCountry != null || query.isNotEmpty() || row.first.startsWith("★"))) {
                val k = key(row.second.first())
                store.favorites = if (k in store.favorites) store.favorites - k else store.favorites + k
                refresh()
            } else Toast.makeText(this, "Open a country and hold a city to save it", Toast.LENGTH_SHORT).show()
            true
        }
        root.addView(wheel, LinearLayout.LayoutParams(-1, 0, 1f))
        refresh()
    }

    private fun back() {
        if (openCountry != null && rows.isNotEmpty()) { openCountry = null; refresh() } else showServers()
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (picking) back() else super.onBackPressed() }

    private fun best(list: List<DataCenter>) = list.mapNotNull { pings[it] }.filter { it >= 0 }.minOrNull()

    private fun refresh() {
        val c = openCountry
        rows = if (c == null && query.isEmpty()) servers.groupBy { country(it.country) }.toList()
        else servers.filter {
            if (query.isNotEmpty()) it.name.contains(query, true) || country(it.country).contains(query, true)
            else country(it.country) == c
        }.map { city(it) to listOf(it) }
        rows = rows.sortedWith(compareBy({ best(it.second) ?: Int.MAX_VALUE }, { it.first }))
        val fav = store.favorites
        if (c == null && query.isEmpty())
            rows = servers.filter { key(it) in fav }.map { "★ ${it.name}" to listOf(it) } + rows
        else rows = rows.map { (n, l) -> (if (key(l.first()) in fav) "★ $n" else n) to l }
            .sortedByDescending { it.first.startsWith("★") }
        heading?.text = c ?: tr("Servers")
        renderStatus(TunnelService.status)
        adapter.notifyDataSetChanged()
    }

    private fun signOut() {
        val hash = store.session
        startService(Intent(this@MainActivity, TunnelService::class.java))
        store.removeActive(); forget()
        showServers(); if (store.session != null) load()
        if (hash != null) background({ api.deleteSessionQuietly(hash) }) {}
    }

    private fun renderStatus(s: String) {
        if ("Firefox account first" in s) Toast.makeText(this, tr("Sign in to your Firefox account first."), Toast.LENGTH_LONG).show()
        val on = s == "Connected"
        val busy = s == "Connecting…"
        statusText?.text = if (on) tr("Protected") else if (s == "Disconnected") tr("Not Connected") else s
        val dc = pending ?: fastest() ?: servers.firstOrNull()
        statusSub?.text = if (on || busy) dc?.let { "${city(it)}, ${it.country}" } ?: ""
            else tr("Pick a server and connect through Windscribe.")
        if (fox) statusSub?.text = "Firefox VPN"
        if (eng.isNotEmpty()) statusSub?.text = if (eng == "tor") "Tor" else if (eng == "v2ray") "V2Ray" else "Opera VPN"
        if (warp) statusSub?.text = if (busy) tr("Finding a gateway. This can take a minute.") else tr("Cloudflare WARP, no account needed.")
        power?.apply {
            contentDescription = if (on || busy) "Disconnect" else "Connect"
            alpha = if (busy) .5f else 1f
        }
        sparks?.active = on || busy
        val hues = when {
            eng == "v2ray" -> listOf("#FFFFFF")
            eng == "tor" -> listOf("#8A4FBF")
            eng == "opera" -> listOf("#FF1B2D")
            fox -> listOf("#FF7A18", "#7B2FF7")
            warp -> listOf("#F48120")
            else -> listOf("#2F6BFF")
        }
        backdrop?.tint(if (on) hues.map { Color.parseColor(it) } else emptyList())
        pill?.let { p ->
            (p.getChildAt(1) as TextView).text = dc?.let { flag(it.country) } ?: "🌐"
            (p.getChildAt(2) as TextView).text = dc?.let { "${country(it.country)} · ${city(it)}" } ?: tr("Loading servers…")
            (p.getChildAt(3) as TextView).text = dc?.let { pings[it] }?.takeIf { it >= 0 }?.let { "$it ms" } ?: ""
        }
    }

    private fun showUsage() {
        val (used, limit) = usage ?: run { usageText?.text = tr("Data usage: loading…"); usageBar?.progress = 0; return }
        fun gb(b: Long) = String.format(Locale.US, "%.2f GB", b / 1073741824.0)
        usageText?.text = if (limit > 0) "${gb(used)} of ${gb(limit)} used · ${gb((limit - used).coerceAtLeast(0))} left"
            else "${gb(used)} used · unlimited"
        usageBar?.visibility = if (limit > 0) View.VISIBLE else View.GONE
        if (local) usageBar?.visibility = View.GONE
        if (limit > 0) usageBar?.progress = (used * 1000 / limit).toInt().coerceIn(0, 1000)
    }

    private fun refreshUsage() {
        val hash = store.session ?: return
        io.execute {
            runCatching { api.getSession(hash) }.onSuccess { s ->
                runOnUiThread { if (hash == store.session) { usage = s.used to s.max; showUsage() } }
            }
        }
    }

    private fun fastest() = pings.filterValues { it >= 0 }.minByOrNull { it.value }?.key

    private fun pingAll() {
        if (servers.isEmpty()) return
        pings.clear(); refresh()
        Toast.makeText(this, "Pinging ${servers.size} servers…", Toast.LENGTH_SHORT).show()
        for (dc in servers) pinger.execute {
            val ms = dc.hosts.take(2).mapNotNull { ping(it) }.minOrNull() ?: -1
            runOnUiThread { pings[dc] = ms; if (picking) refresh() else renderStatus(TunnelService.status) }
        }
    }

    private fun select(dc: DataCenter) {
        pending = dc
        showServers()
        renderStatus(TunnelService.status)
        val ask = VpnService.prepare(this)
        if (ask != null) startActivityForResult(ask, 1) else connect()
    }
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (request == 1 && result == RESULT_OK) { if (local) startWarp() else connect() }
    }
    private fun connect() {
        val dc = pending ?: return
        val hash = store.session ?: return
        background({ api.getCredentials(hash) }) { c ->
            startForegroundService(Intent(this, TunnelService::class.java)
                .putExtra("hosts", dc.hosts.toTypedArray()).putExtra("user", c.username).putExtra("pass", c.password))
        }
    }

    private inner class WheelAdapter : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(i: Int) = rows[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val row = old as? LinearLayout ?: LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(Wheel.ROW)
                setPadding(dp(64), 0, dp(20), 0)
                addView(label("", 22f).apply { setPadding(0, 0, dp(14), 0) })
                addView(label("", 17f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                addView(label("", 14f, green))
            }
            val (name, list) = rows[i]
            (row.getChildAt(0) as TextView).apply {
                text = flag(list.first().country); visibility = if (openCountry == null) View.VISIBLE else View.GONE
            }
            (row.getChildAt(1) as TextView).text = name
            (row.getChildAt(2) as TextView).text = best(list)?.let { "$it ms" }
                ?: if (list.all { pings[it] == -1 }) "no reply" else ""
            return row
        }
    }
}
