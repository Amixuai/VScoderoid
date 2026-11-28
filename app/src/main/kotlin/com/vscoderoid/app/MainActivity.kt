package com.vscoderoid.app

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.provider.DocumentsContract
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.content.res.ColorStateList
import android.widget.TextView
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class MainActivity : Activity() {

    private val BG = Color.parseColor("#1E1E1E")
    private val KEY_BG = Color.parseColor("#2D2D30")
    private val ACCENT = Color.parseColor("#3B9CFF")

    private lateinit var web: WebView
    private lateinit var overlay: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var detailView: TextView
    private lateinit var actionBtn: Button
    private lateinit var logBtn: Button
    private lateinit var bar: ProgressBar
    private lateinit var barText: TextView
    private lateinit var keyBar: HorizontalScrollView

    private var ctrl = false
    private var alt = false
    private var ctrlBtn: Button? = null
    private var altBtn: Button? = null

    private var requested = false
    private var loaded = false
    private val listener: () -> Unit = { render(false) }

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        val frame = FrameLayout(this)
        web = buildWebView(main = true)
        frame.addView(web, FrameLayout.LayoutParams(-1, -1))
        overlay = buildOverlay()
        frame.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        keyBar = buildKeyBar()
        root.addView(keyBar, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        IdeState.addListener(listener)
        if (IdeState.phase == IdeState.Phase.IDLE) requested = false
        render(true)
    }

    override fun onPause() {
        IdeState.removeListener(listener)
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { moveTaskToBack(true) }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        render(true)
    }

    // ------------------------------------------------------------------ state rendering

    private fun render(autoStart: Boolean) {
        if (!Workspace.hasAccess(this)) {
            showOverlay(
                "Storage access needed",
                "Your projects are kept in /storage/emulated/0/.Vscoderoid so they survive uninstall.",
                "Allow access"
            ) { askStorage() }
            return
        }
        if (autoStart && !requested && IdeState.phase == IdeState.Phase.IDLE) {
            requested = true
            IdeService.start(this)
        }
        when (IdeState.phase) {
            IdeState.Phase.IDLE, IdeState.Phase.SETUP, IdeState.Phase.STARTING -> {
                loaded = false
                if (!autoStart && IdeState.phase == IdeState.Phase.IDLE) {
                    requested = false
                    showOverlay("Vscoderoid is stopped", "", "Start") {
                        requested = true
                        IdeService.start(this)
                    }
                } else {
                    showOverlay(IdeState.message.ifEmpty { "Starting…" }, IdeState.detail, null, null)
                }
            }
            IdeState.Phase.READY -> {
                overlay.visibility = View.GONE
                keyBar.visibility = View.VISIBLE
                if (!loaded) { loaded = true; loginAndLoad() }
            }
            IdeState.Phase.ERROR -> {
                loaded = false
                showOverlay(IdeState.message, IdeState.detail, "Retry") {
                    requested = true
                    IdeService.start(this)
                }
            }
        }
    }

    private fun prefs() = getSharedPreferences("ide", MODE_PRIVATE)

    private fun folderUrl(path: String) = "http://127.0.0.1:${Env.PORT}/?folder=" + URLEncoder.encode(path, "UTF-8")

    /** Logs in from Kotlin (so the first page load already opens the right folder), falls back to a form POST. */
    private fun loginAndLoad() {
        val pw = Env.passwordFile(this).readText().trim()
        val body = "password=" + URLEncoder.encode(pw, "UTF-8")
        val target = folderUrl(prefs().getString("folder", "/workspace") ?: "/workspace")
        Thread {
            var ok = false
            try {
                val conn = URL("http://127.0.0.1:${Env.PORT}/login").openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.connectTimeout = 5000
                conn.readTimeout = 10000
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                conn.outputStream.use { it.write(body.toByteArray()) }
                val cookies = conn.headerFields.entries
                    .filter { it.key != null && it.key.equals("Set-Cookie", ignoreCase = true) }
                    .flatMap { it.value }
                if (conn.responseCode in 300..399 && cookies.isNotEmpty()) {
                    val cm = CookieManager.getInstance()
                    cookies.forEach { cm.setCookie("http://127.0.0.1:${Env.PORT}", it) }
                    cm.flush()
                    ok = true
                }
            } catch (e: Exception) { }
            runOnUiThread {
                if (ok) web.loadUrl(target)
                else web.postUrl("http://127.0.0.1:${Env.PORT}/login", body.toByteArray())
            }
        }.start()
    }

    // ------------------------------------------------------------------ Android folder picker

    private fun pickFolder() {
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 3)
        } catch (e: Exception) {
            Toast.makeText(this, "No Android folder picker available", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 3 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val path = guestPathFor(uri)
        if (path == null) {
            Toast.makeText(this, "Only folders on phone storage or SD card can be opened", Toast.LENGTH_LONG).show()
            return
        }
        prefs().edit().putString("folder", path).apply()
        web.loadUrl(folderUrl(path))
    }

    /** content://...externalstorage.../tree/primary:Documents/app  ->  /sdcard/Documents/app inside Debian. */
    private fun guestPathFor(uri: Uri): String? {
        if (uri.authority != "com.android.externalstorage.documents") return null
        val id = DocumentsContract.getTreeDocumentId(uri)
        val i = id.indexOf(':')
        if (i < 0) return null
        val vol = id.substring(0, i)
        val rel = id.substring(i + 1).trim('/')
        val base = if (vol == "primary") "/sdcard" else "/storage/$vol"
        return if (rel.isEmpty()) base else "$base/$rel"
    }


    private fun askStorage() {
        if (Build.VERSION.SDK_INT >= 30) {
            startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            )
        } else {
            requestPermissions(
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE), 2
            )
        }
    }

    private fun showOverlay(title: String, detail: String, btn: String?, onClick: (() -> Unit)? = null) {
        overlay.visibility = View.VISIBLE
        keyBar.visibility = View.GONE
        titleView.text = title
        detailView.text = detail
        logBtn.visibility = if (IdeState.phase == IdeState.Phase.ERROR) View.VISIBLE else View.GONE
        val prog = IdeState.progress
        if (prog == IdeState.HIDDEN || IdeState.phase == IdeState.Phase.ERROR) {
            bar.visibility = View.GONE; barText.visibility = View.GONE
        } else {
            bar.visibility = View.VISIBLE; barText.visibility = View.VISIBLE
            if (prog == IdeState.INDET) bar.isIndeterminate = true
            else { bar.isIndeterminate = false; bar.progress = prog }
            barText.text = IdeState.progressLabel
        }
        if (btn == null) actionBtn.visibility = View.GONE
        else {
            actionBtn.visibility = View.VISIBLE
            actionBtn.text = btn
            actionBtn.setOnClickListener { onClick?.invoke() }
        }
    }

    // ------------------------------------------------------------------ views

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildOverlay(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setBackgroundColor(BG)
        setPadding(dp(24), dp(24), dp(24), dp(24))
        titleView = TextView(context).apply {
            setTextColor(Color.WHITE); textSize = 20f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        }
        detailView = TextView(context).apply {
            setTextColor(Color.parseColor("#BBBBBB")); textSize = 13f; typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12))
        }
        barText = TextView(context).apply {
            setTextColor(Color.WHITE); textSize = 14f; gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8)); visibility = View.GONE
        }
        bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; visibility = View.GONE
            progressTintList = ColorStateList.valueOf(ACCENT)
            indeterminateTintList = ColorStateList.valueOf(ACCENT)
        }
        actionBtn = Button(context).apply { visibility = View.GONE }
        logBtn = Button(context).apply {
            text = "Share log"; visibility = View.GONE
            setOnClickListener { shareLog() }
        }
        addView(titleView, LinearLayout.LayoutParams(-1, -2))
        addView(detailView, LinearLayout.LayoutParams(-1, -2))
        addView(bar, LinearLayout.LayoutParams(-1, dp(10)))
        addView(barText, LinearLayout.LayoutParams(-1, -2))
        addView(actionBtn, LinearLayout.LayoutParams(-2, -2))
        addView(logBtn, LinearLayout.LayoutParams(-2, -2))
    }

    private fun shareLog() {
        val text = try {
            Env.logFile(this).readLines().takeLast(150).joinToString("\n")
        } catch (e: Exception) { "No log available" }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(send, "Share log"))
    }

    private fun buildWebView(main: Boolean): WebView = WebView(this).apply {
        setBackgroundColor(BG)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.mediaPlaybackRequiresUserGesture = false
        if (main) {
            settings.setSupportMultipleWindows(true)
            settings.javaScriptCanOpenWindowsAutomatically = true
        }
        webViewClient = object : WebViewClient() {
            override fun doUpdateVisitedHistory(v: WebView, url: String?, isReload: Boolean) {
                val u = url?.let { Uri.parse(it) } ?: return
                if (u.host == "127.0.0.1") {
                    u.getQueryParameter("folder")?.takeIf { it.startsWith("/") }?.let {
                        prefs().edit().putString("folder", it).apply()
                    }
                }
            }

            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val h = r.url.host
                if (h == "127.0.0.1" || h == "localhost") return false
                try { startActivity(Intent(Intent.ACTION_VIEW, r.url)) } catch (e: Exception) { }
                return true
            }
        }
        if (main) webChromeClient = object : WebChromeClient() {
            // window.open (live preview, localhost servers) opens in a full-screen popup, IDE stays alive.
            override fun onCreateWindow(v: WebView, isDialog: Boolean, isUserGesture: Boolean, msg: Message): Boolean {
                val pop = buildWebView(main = false)
                val dlg = Dialog(this@MainActivity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
                dlg.setContentView(pop)
                dlg.show()
                (msg.obj as WebView.WebViewTransport).webView = pop
                msg.sendToTarget()
                return true
            }
        }
    }

    private fun buildKeyBar(): HorizontalScrollView {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(KEY_BG) }

        fun key(label: String, onClick: () -> Unit): Button = Button(this).apply {
            text = label; isAllCaps = false; textSize = 14f
            setTextColor(Color.WHITE); setBackgroundColor(KEY_BG)
            minWidth = dp(44); minimumWidth = dp(44); minHeight = dp(40); minimumHeight = dp(40)
            setPadding(dp(8), 0, dp(8), 0)
            isFocusable = false; isFocusableInTouchMode = false // keep focus (and the soft keyboard) on the editor
            stateListAnimator = null
            setOnClickListener { onClick() }
            row.addView(this, LinearLayout.LayoutParams(-2, dp(44)))
        }

        key("Folder") { pickFolder() }
        key("Esc") { sendKey(KeyEvent.KEYCODE_ESCAPE) }
        key("Tab") { sendKey(KeyEvent.KEYCODE_TAB) }
        ctrlBtn = key("Ctrl") { ctrl = !ctrl; refreshMods() }
        altBtn = key("Alt") { alt = !alt; refreshMods() }
        key("←") { sendKey(KeyEvent.KEYCODE_DPAD_LEFT) }
        key("↓") { sendKey(KeyEvent.KEYCODE_DPAD_DOWN) }
        key("↑") { sendKey(KeyEvent.KEYCODE_DPAD_UP) }
        key("→") { sendKey(KeyEvent.KEYCODE_DPAD_RIGHT) }
        key("Home") { sendKey(KeyEvent.KEYCODE_MOVE_HOME) }
        key("End") { sendKey(KeyEvent.KEYCODE_MOVE_END) }
        key("PgUp") { sendKey(KeyEvent.KEYCODE_PAGE_UP) }
        key("PgDn") { sendKey(KeyEvent.KEYCODE_PAGE_DOWN) }
        for (ch in "{}[]()<>;:'\"/\\|&~`-_=+*#\$%!@^?") key(ch.toString()) { sendChar(ch) }
        for (l in listOf('c', 'd', 'z', 'l', 'r', 's', 'p')) key("^${l.uppercaseChar()}") { sendCombo(l) }

        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(KEY_BG)
            visibility = View.GONE
            addView(row, ViewGroup.LayoutParams(-2, -2))
        }
    }

    // ------------------------------------------------------------------ developer keyboard helpers

    private fun refreshMods() {
        ctrlBtn?.setTextColor(if (ctrl) ACCENT else Color.WHITE)
        altBtn?.setTextColor(if (alt) ACCENT else Color.WHITE)
    }

    private fun resetMods() { ctrl = false; alt = false; refreshMods() }

    private fun meta(extraCtrl: Boolean = false): Int {
        var m = 0
        if (ctrl || extraCtrl) m = m or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (alt) m = m or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        return m
    }

    private fun fire(code: Int, meta: Int) {
        val t = SystemClock.uptimeMillis()
        web.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
        web.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
    }

    private fun sendKey(code: Int) { fire(code, meta()); resetMods() }

    private fun sendCombo(letter: Char) {
        val code = KeyEvent.keyCodeFromString("KEYCODE_" + letter.uppercaseChar())
        fire(code, meta(extraCtrl = true)); resetMods()
    }

    private fun sendChar(ch: Char) {
        if (ctrl || alt) {
            val code = KeyEvent.keyCodeFromString("KEYCODE_" + ch.uppercaseChar())
            if (code != KeyEvent.KEYCODE_UNKNOWN) { fire(code, meta()); resetMods(); return }
        }
        val events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(charArrayOf(ch))
        events?.forEach { web.dispatchKeyEvent(it) }
        resetMods()
    }

    /** Lets the on-screen Ctrl/Alt toggles also modify keys coming from a hardware keyboard. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val isMod = e.keyCode in intArrayOf(
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT, KeyEvent.KEYCODE_ALT_LEFT,
            KeyEvent.KEYCODE_ALT_RIGHT, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT,
            KeyEvent.KEYCODE_BACK
        )
        if ((ctrl || alt) && !isMod && e.action == KeyEvent.ACTION_DOWN && e.metaState == 0) {
            fire(e.keyCode, meta()); resetMods(); return true
        }
        return super.dispatchKeyEvent(e)
    }
}
