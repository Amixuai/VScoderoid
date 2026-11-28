package com.vscoderoid.app

import android.content.Context
import android.system.Os
import java.io.File
import java.nio.file.Files

/** Builds proot command lines. proot, its loader and libtalloc ship inside the APK as native libs. */
object Proot {
    private fun nativeDir(c: Context) = c.applicationInfo.nativeLibraryDir

    /** Must run before every launch: the native lib dir path can change after an app update. */
    fun prepare(c: Context) {
        val link = File(Env.libDir(c), "libtalloc.so.2")
        if (link.exists() || Files.isSymbolicLink(link.toPath())) link.delete()
        Os.symlink(File(nativeDir(c), "libtalloc.so").absolutePath, link.absolutePath)
        writeFakeProc(c)
        for (d in listOf("sdcard", "storage")) File(Env.rootfs(c), d).mkdirs()

        // Open Folder starts in the home directory when no folder is open: make the public folders visible there.
        for (name in listOf("workspace", "sdcard")) {
            val l = File(Env.rootfs(c), "root/$name")
            if (!Files.isSymbolicLink(l.toPath()) && !l.exists()) {
                l.parentFile?.mkdirs()
                Os.symlink("/$name", l.absolutePath)
            }
        }

        // `vscoderoid-info` shows real storage / memory numbers from inside the terminal
        val info = File(Env.rootfs(c), "usr/local/bin/vscoderoid-info")
        info.parentFile?.mkdirs()
        info.writeText(c.assets.open("scripts/info.sh").bufferedReader().readText().replace("\r\n", "\n"))
        Os.chmod(info.path, 0x1ED)
    }

    private fun writeFakeProc(c: Context) {
        val d = Env.fake(c)
        val cpus = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val stat = StringBuilder("cpu  1957 0 2877 93280 262 342 254 87 0 0\n")
        for (i in 0 until cpus) stat.append("cpu$i 31 0 226 12027 82 10 4 9 0 0\n")
        stat.append("intr 0\nctxt 0\nbtime 1700000000\nprocesses 1\nprocs_running 1\nprocs_blocked 0\n")
        File(d, "stat").writeText(stat.toString())
        File(d, "loadavg").writeText("0.12 0.07 0.02 2/165 765\n")
        File(d, "uptime").writeText("10000.00 10000.00\n")
        File(d, "version").writeText("Linux version 6.1.0-vscoderoid (proot) #1 SMP PREEMPT\n")
        File(d, "vmstat").writeText("nr_free_pages 1\nnr_zone_inactive_anon 1\n")
    }

    fun builder(c: Context, shellCmd: String): ProcessBuilder {
        val root = Env.rootfs(c).absolutePath
        val fake = Env.fake(c).absolutePath
        val shm = File(Env.tmp(c), "shm").apply { mkdirs() }.absolutePath
        val nd = nativeDir(c)

        val a = mutableListOf(
            "$nd/libproot.so", "--link2symlink", "--kill-on-exit", "-0",
            "--rootfs=$root", "--cwd=/root",
            "-b", "/dev", "-b", "/proc", "-b", "/sys", "-b", "$shm:/dev/shm",
            "-b", "/proc/self/fd:/dev/fd",
            "-b", "/proc/self/fd/0:/dev/stdin",
            "-b", "/proc/self/fd/1:/dev/stdout",
            "-b", "/proc/self/fd/2:/dev/stderr"
        )
        for (n in listOf("stat", "loadavg", "uptime", "version", "vmstat")) {
            a += listOf("-b", "$fake/$n:/proc/$n")
        }
        a += listOf("-b", "${Env.workspace().absolutePath}:/workspace")
        // Whole phone storage is reachable from Open Folder / terminal: /sdcard and /storage/<volume>.
        a += listOf("-b", "${Env.workspace().parentFile!!.absolutePath}:/sdcard")
        a += listOf("-b", "/storage:/storage")
        a += listOf(
            "/usr/bin/env", "-i",
            "HOME=/root", "USER=root", "LOGNAME=root", "LANG=C.UTF-8",
            "TERM=xterm-256color", "SHELL=/bin/bash", "TMPDIR=/tmp",
            "PATH=/root/.cargo/bin:/usr/local/gradle/bin:/opt/kotlinc/bin:/root/.dotnet:" +
                "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "DOTNET_ROOT=/root/.dotnet", "DOTNET_CLI_TELEMETRY_OPTOUT=1",
            // /workspace lives on shared storage: no symlinks, no exec bit. Keep build output elsewhere.
            "CARGO_TARGET_DIR=/root/.cargo-target",
            "npm_config_bin_links=false",
            // Android denies os.networkInterfaces() to apps; the shim returns loopback instead of throwing.
            "NODE_OPTIONS=--require=/opt/vscoderoid/node-shim.js",
            "DEBIAN_FRONTEND=noninteractive",
            "/bin/bash", "-lc", shellCmd
        )

        val pb = ProcessBuilder(a)
        pb.environment().apply {
            clear()
            put("PROOT_LOADER", "$nd/libproot-loader.so")
            put("PROOT_TMP_DIR", Env.tmp(c).absolutePath)
            put("LD_LIBRARY_PATH", Env.libDir(c).absolutePath + ":" + nd)
        }
        pb.redirectErrorStream(true)
        return pb
    }

    /** Runs a script from /opt/vscoderoid inside Debian, streaming output to [log]. Returns exit code. */
    fun runScript(c: Context, script: String, log: (String) -> Unit): Int {
        val p = builder(c, "bash /opt/vscoderoid/$script").start()
        p.inputStream.bufferedReader().forEachLine { log(it) }
        return p.waitFor()
    }
}
