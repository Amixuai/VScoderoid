package com.vscoderoid.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.FileObserver
import androidx.core.content.ContextCompat
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object Workspace {
    /** True when the app can create and use /storage/emulated/0/.VScoderoid-Pro by path (no picker needed). */
    fun canUseDirect(): Boolean {
        val d = Env.publicWorkspace()
        return try {
            d.mkdirs()
            if (!d.isDirectory) return false
            val nomedia = File(d, ".nomedia")
            if (!nomedia.exists()) nomedia.createNewFile()
            selfTestRetry(d) == null
        } catch (e: Exception) { false }
    }

    fun hasAccess(c: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(c, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    /** Creates /storage/emulated/0/.Vscoderoid and the .nomedia file. Nothing else is created. */
    fun ensure(): File {
        val d = Env.workspace()
        d.mkdirs()
        val nomedia = File(d, ".nomedia")
        if (!nomedia.exists()) nomedia.createNewFile()
        return d
    }

    /** Real write / read / rename / delete test. Returns null on success, else an error text. */
    fun selfTest(d: File = Env.workspace()): String? {
        // unique names: two checks running at once must never touch each other's files
        val tag = System.nanoTime().toString(36)
        val a = File(d, ".vscoderoid-selftest-a-$tag")
        val b = File(d, ".vscoderoid-selftest-b-$tag")
        return try {
            d.listFiles { f -> f.name.startsWith(".vscoderoid-selftest-") && System.currentTimeMillis() - f.lastModified() > 60_000 }
                ?.forEach { it.delete() }
            a.writeText("ok")
            if (!a.renameTo(b)) return "rename failed"
            if (b.readText() != "ok") return "read-back mismatch"
            if (!b.delete()) return "delete failed"
            null
        } catch (e: Exception) {
            a.delete(); b.delete()
            e.message ?: e.toString()
        }
    }

    /** The check can fail for a moment on shared storage; try a few times before giving up. */
    fun selfTestRetry(d: File = Env.workspace(), tries: Int = 3): String? {
        var err: String? = null
        repeat(tries) { i ->
            err = selfTest(d)
            if (err == null) return null
            if (i < tries - 1) Thread.sleep(300)
        }
        return err
    }

    /** Checks whether file-change events are delivered on shared storage (informational only). */
    @Suppress("DEPRECATION")
    fun watcherWorks(): Boolean {
        val d = Env.workspace()
        val latch = CountDownLatch(1)
        val name = ".vscoderoid-watch-test"
        val obs = object : FileObserver(d.absolutePath, CREATE or MODIFY or CLOSE_WRITE) {
            override fun onEvent(event: Int, path: String?) {
                if (path == name) latch.countDown()
            }
        }
        val f = File(d, name)
        return try {
            obs.startWatching()
            f.writeText("x")
            latch.await(3, TimeUnit.SECONDS)
        } catch (e: Exception) {
            false
        } finally {
            obs.stopWatching(); f.delete()
        }
    }
}
