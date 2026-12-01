package com.vscoderoid.app

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.provider.DocumentsContract
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.content.res.ColorStateList
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class MainActivity : Activity() {

    private val BG = Color.parseColor("#1E1E1E")
    private val ACCENT = Color.parseColor("#3B9CFF")

    private lateinit var web: ModWebView
    private lateinit var overlay: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var detailView: TextView
    private lateinit var actionBtn: Button
    private lateinit var action2Btn: Button
    private lateinit var logBtn: Button
    private lateinit var bar: ProgressBar
    private lateinit var barText: TextView
    private lateinit var keyBar: KeyBar

    private companion object {
        const val REQ_FOLDER = 3
        const val REQ_FILE = 4
    }

    private var requested = false
    private var loaded = false
    private val listener: () -> Unit = { render(false) }

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Env.init(this)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
        )

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        val frame = FrameLayout(this)
        web = buildWebView(main = true)
        frame.addView(web, FrameLayout.LayoutParams(-1, -1))
        overlay = buildOverlay()
        frame.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        keyBar = KeyBar(this, web)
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
        if (code == 2) storageStage = 1
        render(true)
    }

    // ------------------------------------------------------------------ state rendering

    private fun render(autoStart: Boolean) {
        if (!ensureStorage()) return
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

    private var storageStage = 0

    /** Decides where projects live. Returns false while the user still has to choose. */
    private fun ensureStorage(): Boolean {
        val mode = prefs().getString("storage", "") ?: ""
        if (mode == "saf") { Env.init(this); return true }
        if (mode == "direct") { Env.init(this); return true } // the service re-checks it when it starts
        if (Workspace.canUseDirect()) {
            if (mode != "direct") prefs().edit().putString("storage", "direct").apply()
            Env.init(this)
            return true
        }
        if (mode == "direct") prefs().edit().putString("storage", "").apply()
        val more = storageStage >= 1 && Build.VERSION.SDK_INT >= 30
        showOverlay(
            "Where should your projects live?",
            if (!more) "Recommended: allow storage access. Projects then live in /storage/emulated/0/.VScoderoid-Pro and any folder you pick opens directly.\n\nOr continue without it: projects stay inside the app, and a folder you pick is copied in and synced back."
            else "Android is still blocking direct access. You can also turn on 'All files access' (optional), or continue without it.",
            if (!more) "Allow storage access" else "Open the All files access setting",
            btn2 = "Continue without storage access",
            onClick2 = { prefs().edit().putString("storage", "saf").apply(); Env.init(this); render(true) },
            onClick = { if (!more) askStoragePermission() else askAllFiles() }
        )
        return false
    }

    private fun askStoragePermission() {
        requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE), 2)
    }

    private fun askAllFiles() {
        if (Build.VERSION.SDK_INT >= 30) {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        }
    }

    private fun showOverlay(
        title: String, detail: String, btn: String?,
        btn2: String? = null, onClick2: (() -> Unit)? = null, onClick: (() -> Unit)? = null
    ) {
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
        if (btn2 == null) action2Btn.visibility = View.GONE
        else {
            action2Btn.visibility = View.VISIBLE
            action2Btn.text = btn2
            action2Btn.setOnClickListener { onClick2?.invoke() }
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
        action2Btn = Button(context).apply { visibility = View.GONE }
        logBtn = Button(context).apply {
            text = "Share log"; visibility = View.GONE
            setOnClickListener { shareLog() }
        }
        addView(titleView, LinearLayout.LayoutParams(-1, -2))
        addView(detailView, LinearLayout.LayoutParams(-1, -2))
        addView(bar, LinearLayout.LayoutParams(-1, dp(10)))
        addView(barText, LinearLayout.LayoutParams(-1, -2))
        addView(actionBtn, LinearLayout.LayoutParams(-2, -2))
        addView(action2Btn, LinearLayout.LayoutParams(-2, -2))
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

    private fun buildWebView(main: Boolean): ModWebView = ModWebView(this).apply {
        setBackgroundColor(BG)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.mediaPlaybackRequiresUserGesture = false
        if (main) {
            settings.setSupportMultipleWindows(true)
            settings.javaScriptCanOpenWindowsAutomatically = true
            addJavascriptInterface(Bridge(), "VSCAndroid")
        }
        webViewClient = object : WebViewClient() {
            override fun doUpdateVisitedHistory(v: WebView, url: String?, isReload: Boolean) {
                val u = url?.let { Uri.parse(it) } ?: return
                if (main && u.host == "127.0.0.1") {
                    u.getQueryParameter("folder")?.takeIf { it.startsWith("/") }?.let { f ->
                        val c = canonical(f)
                        if (c != f) { v.post { v.loadUrl(folderUrl(c)) }; return }
                        prefs().edit().putString("folder", f).apply()
                    }
                }
            }

            override fun onPageFinished(v: WebView, url: String?) {
                if (main && url != null && Uri.parse(url).host == "127.0.0.1") {
                    v.evaluateJavascript(WebInjection.PAGE_SCRIPT, null)
                    v.requestFocus()
                }
            }

            /** Never leave the user on a browser error page while the local server restarts: retry quietly. */
            override fun onReceivedError(v: WebView, req: WebResourceRequest, err: WebResourceError) {
                if (req.isForMainFrame && req.url.host == "127.0.0.1" && IdeState.phase == IdeState.Phase.READY) {
                    v.postDelayed({ if (IdeState.phase == IdeState.Phase.READY) v.reload() }, 1500)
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

    // ------------------------------------------------------------------ Android pickers (Show Local button)

    /** Called from the "Show Local" button that the page script adds next to OK in Open Folder / Open File. */
    private inner class Bridge {
        @JavascriptInterface
        fun pick(kind: String) {
            runOnUiThread { if (kind == "folder") pickFolder() }
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun pickFolder() {
        try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_FOLDER) }
        catch (e: Exception) { toast("No Android folder picker available") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQ_FOLDER || resultCode != RESULT_OK || uri == null) return
        openPickedFolder(uri)
    }

    private fun hostPathOf(guest: String): File? = when {
        guest == "/sdcard" || guest.startsWith("/sdcard/") ->
            File(Environment.getExternalStorageDirectory(), guest.removePrefix("/sdcard"))
        guest.startsWith("/storage/") -> File(guest)
        else -> null
    }

    private fun openPickedFolder(uri: Uri) {
        val p = guestPath(DocumentsContract.getTreeDocumentId(uri), uri)
        val host = p?.let { hostPathOf(it) }
        if (!Env.privateMode && p != null && host != null && host.isDirectory && host.canWrite()) {
            web.loadUrl(folderUrl(canonical(p)))          // direct: no copy, no links
            return
        }
        toast("Copying the folder into the app. Changes are synced back to it automatically.")
        Thread {
            try {
                val m = SafMirrors.open(this, uri)
                runOnUiThread { web.loadUrl(folderUrl("/saf/" + m.id)) }
            } catch (e: Exception) {
                runOnUiThread { toast("Could not open that folder: ${e.message}") }
            }
        }.start()
    }

    /** content://...externalstorage.../primary:Documents/app  ->  /sdcard/Documents/app inside Debian. */
    private fun guestPath(id: String, uri: Uri): String? {
        if (uri.authority != "com.android.externalstorage.documents") return null
        val i = id.indexOf(':')
        if (i < 0) return null
        val vol = id.substring(0, i)
        val rel = id.substring(i + 1).trim('/')
        val base = if (vol == "primary") "/sdcard" else "/storage/$vol"
        return if (rel.isEmpty()) base else "$base/$rel"
    }

    /** One name per folder: the workspace is always /workspace, never /sdcard/.Vscoderoid (debugger and git paths match). */
    private fun canonical(path: String): String {
        val low = path.lowercase()
        for (r in listOf("/sdcard/.vscoderoid-pro", "/storage/emulated/0/.vscoderoid-pro", "/storage/self/primary/.vscoderoid-pro")) {
            if (low == r || low.startsWith("$r/")) return "/workspace" + path.substring(r.length)
        }
        return path
    }

    // ------------------------------------------------------------------ Volume Down = show / hide the soft keyboard

    private fun keyboardVisible() =
        ViewCompat.getRootWindowInsets(web)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private fun toggleKeyboard() {
        val imm = getSystemService(InputMethodManager::class.java)
        if (keyboardVisible()) { imm.hideSoftInputFromWindow(web.windowToken, 0); return }
        web.requestFocus()
        web.evaluateJavascript(WebInjection.FOCUS_INPUT, null)
        web.postDelayed({ imm.showSoftInput(web, InputMethodManager.SHOW_IMPLICIT) }, 60)
        web.postDelayed({ if (!keyboardVisible()) imm.showSoftInput(web, InputMethodManager.SHOW_IMPLICIT) }, 500)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && IdeState.phase == IdeState.Phase.READY) {
            if (event.repeatCount == 0) toggleKeyboard()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && IdeState.phase == IdeState.Phase.READY) return true
        return super.onKeyUp(keyCode, event)
    }

    /** Lets the on-screen Ctrl/Alt/Shift also modify keys that come from a hardware keyboard. */
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val skip = e.keyCode in intArrayOf(
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT, KeyEvent.KEYCODE_ALT_LEFT,
            KeyEvent.KEYCODE_ALT_RIGHT, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT,
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_MENU
        )
        if (web.anyMod() && !skip && e.action == KeyEvent.ACTION_DOWN && e.metaState == 0) {
            web.fireKey(e.keyCode, web.metaState()); web.clearMods(); return true
        }
        return super.dispatchKeyEvent(e)
    }
}
