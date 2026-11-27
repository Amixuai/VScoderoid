package com.vscoderoid.app

import android.content.Context
import android.os.Environment
import java.io.File

/** All paths and constants in one place. */
object Env {
    const val PORT = 8080

    // Official Debian 13 (trixie) ARM64 root filesystem published by the Debian project (debuerreotype).
    const val ROOTFS_URL =
        "https://raw.githubusercontent.com/debuerreotype/docker-debian-artifacts/dist-arm64v8/trixie/rootfs.tar.xz"

    fun rootfs(c: Context) = File(c.filesDir, "rootfs")
    fun tmp(c: Context) = File(c.filesDir, "tmp").apply { mkdirs() }
    fun fake(c: Context) = File(c.filesDir, "fake").apply { mkdirs() }
    fun libDir(c: Context) = File(c.filesDir, "lib").apply { mkdirs() }
    fun logFile(c: Context) = File(c.filesDir, "setup.log")
    fun passwordFile(c: Context) = File(c.filesDir, "ide.pw")
    fun marker(c: Context, name: String) = File(rootfs(c), "var/lib/vscoderoid/$name")

    /** Public hidden workspace: /storage/emulated/0/.Vscoderoid (with a .nomedia file inside). */
    fun workspace() = File(Environment.getExternalStorageDirectory(), ".Vscoderoid")
}
