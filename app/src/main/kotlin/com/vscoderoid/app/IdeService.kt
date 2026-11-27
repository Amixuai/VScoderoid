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
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom

/**
 * Foreground service that prepares Debian (first run), starts code-server inside proot,
 * then runs the optional heavy toolchain install in the background.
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
        server?.destroy()
        releaseWake()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ main flow

    private fun runAll() {
        val c = applicationContext
        try {
            IdeState.set(IdeState.Phase.SETUP, "Preparing workspace")
            val logf = Env.logFile(c)
            if (logf.exists() && logf.length() > 2_000_000) logf.delete()

            Workspace.ensure()
            Workspace.selfTest()?.let { throw IOException("Workspace read/write test failed: $it") }
            log("Workspace OK at ${Env.workspace()}; file watcher events: ${Workspace.watcherWorks()}")

            acquireWake()
            RootfsInstaller(c, this::log).ensureRootfs()
            Proot.prepare(c)

            if (!Env.marker(c, "core.done").exists()) {
                IdeState.set(IdeState.Phase.SETUP, "Installing development tools (first run only)")
                setNotif("Installing development tools…")
                val rc = Proot.runScript(c, "core.sh", this::log)
                if (rc != 0 || !Env.marker(c, "core.done").exists()) {
                    throw IOException("Core setup failed (exit $rc). Last log lines are shown above; full log: ${Env.logFile(c)}")
                }
            }
            releaseWake()
            if (stopping) return

            writeConfig()
            IdeState.set(IdeState.Phase.STARTING, "Starting editor")
            setNotif("Editor running")
            startServer()
            if (!waitHealthy()) throw IOException("Editor did not start. See log.")
            IdeState.set(IdeState.Phase.READY, "")

            if (!Env.marker(c, "stage2.done").exists() && !stopping) {
                acquireWake()
                setNotif("Installing compilers, debuggers and extensions…")
                val rc = Proot.runScript(c, "stage2.sh", this::log)
                log("stage2 finished with exit $rc")
                releaseWake()
                setNotif("Editor running")
            }

            server?.waitFor()
            if (!stopping) IdeState.set(IdeState.Phase.ERROR, "Editor stopped unexpectedly", lastLogLines())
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

    private fun buildNotif(text: String): Notification {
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

    private fun setNotif(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotif(text))
    }
}
