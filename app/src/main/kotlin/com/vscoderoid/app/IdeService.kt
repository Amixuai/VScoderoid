package com.vscoderoid.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.SecureRandom

/**
 * Foreground service that prepares Debian (first run), starts code-server inside proot and keeps it alive.
 * Compilers, SDKs, libraries and extensions are never installed here: the user installs them.
 */
class IdeService : Service() {

    companion object {
        const val ACTION_STOP = "com.vscoderoid.app.STOP"
        private const val NOTIF_ID = 1

        fun start(c: Context) {
            val i = Intent(c, IdeService::class.java)
            c.startForegroundService(i)
        }
    }

    @Volatile private var stopping = false
    private var worker: Thread? = null
    private var server: Process? = null
    private var wake: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        Env.init(applicationContext)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopAll(); return START_NOT_STICKY }
        startFg("Starting Vscoderoid")
        if (worker?.isAlive != true) {
            stopping = false
            worker = Thread({ runAll() }, "ide-main").also { it.start() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopping = true
        if (Build.VERSION.SDK_INT >= 29) {
            thermalListener?.let { getSystemService(PowerManager::class.java).removeThermalStatusListener(it) }
        }
        server?.destroy()
        releaseWake()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ main flow

    private fun runAll() {
        val c = applicationContext
        val setupStart = SystemClock.elapsedRealtime()
        val firstRun = !Env.marker(c, "core.done").exists()
        try {
            IdeState.set(IdeState.Phase.SETUP, "Preparing workspace")
            val logf = Env.logFile(c)
            if (logf.exists() && logf.length() > 2_000_000) logf.delete()

            if (!Env.privateMode && !Workspace.canUseDirect()) {
                getSharedPreferences("ide", MODE_PRIVATE).edit().putString("storage", "").apply()
                throw IOException("Storage access is no longer available. Tap Retry and choose again.")
            }
            Workspace.ensure()
            Workspace.selfTestRetry()?.let { log("WARNING: workspace self-test: $it (continuing)") }
            log("Workspace OK at ${Env.workspace()}; file watcher events: ${Workspace.watcherWorks()}")

            acquireWake()
            val installer = RootfsInstaller(c, this::log)
            installer.ensureRootfs()
            Proot.prepare(c)
            SettingsMigration.run(c)
            if (!Env.marker(c, "core.done").exists()) installer.prefetchToolArchives()

            if (!Env.marker(c, "core.done").exists()) {
                IdeState.set(IdeState.Phase.SETUP, "Setting up the environment (first run only)")
                setNotif("Setting up the environment…")
                resetSteps()
                val rc = Proot.runScript(c, "core.sh") { handleScriptLine(it, false) }
                if (rc != 0 || !Env.marker(c, "core.done").exists()) {
                    throw IOException("Core setup failed (exit $rc). Last log lines are shown above; full log: ${Env.logFile(c)}")
                }
            }
            releaseWake()
            if (stopping) return
            if (firstRun) writeMetric("first_setup_seconds", ((SystemClock.elapsedRealtime() - setupStart) / 1000).toString())

            writeConfig()
            IdeState.set(IdeState.Phase.STARTING, "Starting editor")
            setNotif("Editor running")
            val serverStart = SystemClock.elapsedRealtime()
            startServer()
            if (!waitHealthy()) throw IOException("Editor did not start. See log.")
            writeMetric("editor_startup_seconds", ((SystemClock.elapsedRealtime() - serverStart) / 1000).toString())
            IdeState.set(IdeState.Phase.READY, "")
            watchThermal()
            measureStorageOnce()
            startSafSync()

            if (!Env.marker(c, "node-shared.done").exists() && !stopping) {
                Proot.runScript(c, "dedupe-node.sh") { log(it) }
            }
            if (!Env.marker(c, "ext-cleanup.done").exists() && !stopping) {
                Proot.runScript(c, "cleanup-ext.sh") { log(it) }
            }

            superviseServer()
        } catch (e: InterruptedException) {
            // stopping
        } catch (e: Exception) {
            log("ERROR: ${e.message}")
            IdeState.set(IdeState.Phase.ERROR, e.message ?: "Setup failed", lastLogLines())
        } finally {
            releaseWake()
        }
    }

    private fun writeConfig() {
        val c = applicationContext
        val pwf = Env.passwordFile(c)
        if (!pwf.exists()) {
            val b = ByteArray(16); SecureRandom().nextBytes(b)
            pwf.writeText(b.joinToString("") { "%02x".format(it) })
        }
        val pw = pwf.readText().trim()
        val cfg = File(Env.rootfs(c), "root/.config/code-server/config.yaml")
        cfg.parentFile?.mkdirs()
        cfg.writeText("bind-addr: 127.0.0.1:${Env.PORT}\nauth: password\npassword: $pw\ncert: false\n")
    }

    private fun startServer() {
        val cmd = "exec code-server --disable-telemetry --disable-update-check --disable-workspace-trust /workspace"
        val p = Proot.builder(applicationContext, cmd).start()
        server = p
        Thread {
            try { p.inputStream.bufferedReader().forEachLine { log("[code-server] $it") } } catch (e: Exception) { }
        }.start()
    }

    /** Keeps the editor server alive. If it dies it is restarted and the WebView reconnects by itself. */
    private fun superviseServer() {
        var failures = 0
        while (!stopping) {
            val started = SystemClock.elapsedRealtime()
            server?.waitFor()
            if (stopping) return
            if (SystemClock.elapsedRealtime() - started > 120_000) failures = 0
            failures++
            if (failures > 5) {
                IdeState.set(IdeState.Phase.ERROR, "Editor keeps stopping", lastLogLines())
                return
            }
            log("code-server exited; restarting (attempt $failures)")
            IdeState.set(IdeState.Phase.STARTING, "Restarting editor")
            Thread.sleep(1000L * failures)
            startServer()
            if (!waitHealthy()) { server?.destroy(); continue }
            IdeState.set(IdeState.Phase.READY, "") // MainActivity reloads the page when READY returns
        }
    }

    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null

    /** Detects thermal throttling (Android 10+): logs it and tells the user in the notification. */
    private fun watchThermal() {
        if (Build.VERSION.SDK_INT < 29 || thermalListener != null) return
        val pm = getSystemService(PowerManager::class.java)
        val l = PowerManager.OnThermalStatusChangedListener { status ->
            log("thermal status: $status")
            writeMetric("thermal_status_last", status.toString())
            if (status >= PowerManager.THERMAL_STATUS_SEVERE) {
                setNotif("Phone is hot (thermal level $status): Android may slow builds down")
            } else if (IdeState.phase == IdeState.Phase.READY) {
                setNotif("Editor running")
            }
        }
        thermalListener = l
        pm.addThermalStatusListener(l)
    }

    @Synchronized
    private fun writeMetric(key: String, value: String) {
        try {
            val f = File(Env.rootfs(applicationContext), "var/lib/vscoderoid/metrics.txt")
            f.parentFile?.mkdirs()
            val lines = if (f.exists()) f.readLines().filterNot { it.startsWith("$key=") } else emptyList()
            f.writeText((lines + "$key=$value").joinToString("\n") + "\n")
        } catch (e: Exception) { }
    }

    /** Records APK size and Linux environment size once (read them with `vscoderoid-info`). */
    private fun measureStorageOnce() {
        Thread {
            try {
                writeMetric("apk_bytes", File(applicationInfo.sourceDir).length().toString())
                val f = File(Env.rootfs(applicationContext), "var/lib/vscoderoid/metrics.txt")
                if (f.exists() && f.readText().contains("rootfs_bytes=")) return@Thread
                var total = 0L
                Files.walkFileTree(Env.rootfs(applicationContext).toPath(), object : SimpleFileVisitor<Path>() {
                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        total += attrs.size(); return FileVisitResult.CONTINUE
                    }
                    override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
                })
                writeMetric("rootfs_bytes", total.toString())
            } catch (e: Exception) { }
        }.start()
    }

    /** Writes edits made in mirrored (picked) folders back to them, and pulls outside changes in. */
    private fun startSafSync() {
        Thread({
            var tick = 0
            while (!stopping) {
                try { Thread.sleep(4000) } catch (e: InterruptedException) { return@Thread }
                try {
                    SafMirrors.pushAll(applicationContext)
                    if (++tick % 15 == 0) SafMirrors.pullAll(applicationContext)
                } catch (e: Exception) { log("folder sync: ${e.message}") }
            }
        }, "saf-sync").start()
    }

    private fun waitHealthy(): Boolean {
        val end = System.currentTimeMillis() + 180_000
        while (System.currentTimeMillis() < end && !stopping) {
            if (server?.isAlive != true) return false
            try {
                val conn = URL("http://127.0.0.1:${Env.PORT}/healthz").openConnection() as HttpURLConnection
                conn.connectTimeout = 1000; conn.readTimeout = 1000
                if (conn.responseCode == 200) return true
            } catch (e: Exception) { }
            Thread.sleep(1000)
        }
        return false
    }

    private fun stopAll() {
        stopping = true
        server?.destroy()
        server?.destroyForcibly()
        worker?.interrupt()
        releaseWake()
        IdeState.set(IdeState.Phase.IDLE, "")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ------------------------------------------------------------------ script progress

    private var stepStart = 0
    private var stepEnd = 100
    private var stepLabel = ""
    private var lastNotify = 0L

    private fun resetSteps() { stepStart = 0; stepEnd = 100; stepLabel = "" }

    /** Scripts print "##STEP <from> <to> <label>"; apt prints dlstatus:/pmstatus: lines (APT::Status-Fd). */
    private fun handleScriptLine(line: String, background: Boolean) {
        when {
            line.startsWith("##STEP ") -> {
                val p = line.split(" ", limit = 4)
                if (p.size < 4) return
                stepStart = p[1].toIntOrNull() ?: stepStart
                stepEnd = p[2].toIntOrNull() ?: stepEnd
                stepLabel = p[3]
                log("[step] $stepLabel")
                publish(stepStart, stepLabel, background)
            }
            line.startsWith("dlstatus:") || line.startsWith("pmstatus:") -> {
                val f = line.split(":")
                val pct = f.getOrNull(2)?.toDoubleOrNull() ?: return
                val download = line.startsWith("dlstatus:")
                val inner = if (download) pct / 200.0 else 0.5 + pct / 200.0
                val overall = stepStart + ((stepEnd - stepStart) * inner).toInt()
                val what = if (download) "downloading packages" else "installing packages"
                publish(overall, "$stepLabel – $what", background)
            }
            else -> log(line)
        }
    }

    private fun publish(pct: Int, label: String, background: Boolean) {
        val p = pct.coerceIn(0, 100)
        if (!background) {
            IdeState.setProgress(p, "$label\n$p%")
        } else {
            val now = System.currentTimeMillis()
            if (now - lastNotify > 1000) { lastNotify = now; setNotif(label, p) }
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun log(line: String) {
        try { Env.logFile(applicationContext).appendText(line + "\n") } catch (e: Exception) { }
        IdeState.setDetail(line.take(160))
    }

    private fun lastLogLines(): String = try {
        Env.logFile(applicationContext).readLines().takeLast(12).joinToString("\n")
    } catch (e: Exception) { "" }

    /** Wake lock only while installing (auto-expires); never held while just editing. */
    private fun acquireWake() {
        val pm = getSystemService(PowerManager::class.java)
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vscoderoid:install").apply {
            acquire(2 * 60 * 60 * 1000L)
        }
    }

    private fun releaseWake() {
        try { wake?.takeIf { it.isHeld }?.release() } catch (e: Exception) { }
        wake = null
    }

    private fun buildNotif(text: String, pct: Int = -1): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("ide", "Vscoderoid", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, IdeService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, "ide")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Vscoderoid")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .apply { if (pct >= 0) setProgress(100, pct, false) }
            .addAction(
                Notification.Action.Builder(
                    android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                    "Stop", stop
                ).build()
            )
            .build()
    }

    private fun startFg(text: String) {
        val n = buildNotif(text)
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF_ID, n)
    }

    private fun setNotif(text: String, pct: Int = -1) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotif(text, pct))
    }
}
