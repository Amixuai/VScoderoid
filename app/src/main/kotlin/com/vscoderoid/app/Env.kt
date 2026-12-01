package com.vscoderoid.app

import android.content.Context
import android.os.Environment
import java.io.File

/** All paths and constants in one place. */
object Env {
    const val PORT = 8080

    // Official Debian 13 (trixie) ARM64 root filesystem built by the Debian project (debuerreotype).
    // The repository layout changed over time, so several known locations are tried in order.
    private const val DEB = "https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/dist-arm64v8/trixie"
    val ROOTFS_URLS = listOf(
        "$DEB/slim/oci/blobs/rootfs.tar.gz",
        "$DEB/oci/blobs/rootfs.tar.gz",
        "$DEB/slim/rootfs.tar.xz",
        "$DEB/rootfs.tar.xz"
    )

    fun rootfs(c: Context) = File(c.filesDir, "rootfs")
    fun tmp(c: Context) = File(c.filesDir, "tmp").apply { mkdirs() }
    fun fake(c: Context) = File(c.filesDir, "fake").apply { mkdirs() }
    fun libDir(c: Context) = File(c.filesDir, "lib").apply { mkdirs() }
    fun logFile(c: Context) = File(c.filesDir, "setup.log")
    fun passwordFile(c: Context) = File(c.filesDir, "ide.pw")
    fun marker(c: Context, name: String) = File(rootfs(c), "var/lib/vscoderoid/$name")

    /** Public hidden workspace: /storage/emulated/0/.Vscoderoid (with a .nomedia file inside). */
    @Volatile var privateMode = false
        private set
    private var privateDir: File? = null

    fun init(c: Context) {
        privateDir = File(c.filesDir, "workspace")
        privateMode = c.getSharedPreferences("ide", Context.MODE_PRIVATE).getString("storage", "") == "saf"
    }

    /** Default public workspace: /storage/emulated/0/.VScoderoid-Pro (with a .nomedia file inside). */
    fun publicWorkspace() = File(Environment.getExternalStorageDirectory(), ".VScoderoid-Pro")

    /** The folder that appears as /workspace in Debian. Private when the user chose not to give storage access. */
    fun workspace(): File = if (privateMode) (privateDir ?: File("/data/local/tmp/vscoderoid-ws")) else publicWorkspace()

    /** Copies of folders picked through the Android folder picker (shown as /saf in Debian). */
    fun mirrors(c: Context) = File(c.filesDir, "mirrors").apply { mkdirs() }
}
