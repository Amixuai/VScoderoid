package com.vscoderoid.app

import android.content.Context
import android.system.Os
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/** Downloads, verifies, unpacks and configures the Debian 13 ARM64 root filesystem. */
class RootfsInstaller(private val c: Context, private val log: (String) -> Unit) {

    private val root get() = Env.rootfs(c)
    private val doneFlag get() = File(root, ".vscoderoid-extracted")

    fun isReady() = doneFlag.exists() && File(root, "etc/debian_version").exists()

    fun ensureRootfs() {
        if (isReady()) { installScripts(); return }

        val tarball = File(c.filesDir, "rootfs.tar.download")
        IdeState.set(IdeState.Phase.SETUP, "Downloading Debian 13 (ARM64)")
        var usedLine = ""
        Downloader.download(Env.ROOTFS_URLS, tarball, "Debian 13 base system") { l ->
            log(l)
            if (l.startsWith("Downloaded")) usedLine = l
        }
        val downloadBytes = tarball.length()

        IdeState.set(IdeState.Phase.SETUP, "Unpacking Debian")
        deleteTree(root)
        root.mkdirs()
        extract(tarball, root)
        configure()
        installScripts()
        File(root, "var/lib/vscoderoid/rootfs-source.txt").apply {
            parentFile?.mkdirs()
            writeText("$usedLine\ndownload_bytes=$downloadBytes\n")
        }
        doneFlag.writeText("ok")
        tarball.delete()
        log("Debian rootfs ready")
    }

    /** Downloads Node.js and code-server with progress so the install script does not have to. Best effort. */
    fun prefetchToolArchives() {
        val dl = File(root, "opt/vscoderoid/dl").apply { mkdirs() }
        try {
            val node = File(dl, "node.tar.xz")
            if (!node.exists()) {
                IdeState.set(IdeState.Phase.SETUP, "Downloading Node.js")
                val base = "https://nodejs.org/dist/latest-v22.x"
                val line = Downloader.httpText("$base/SHASUMS256.txt").lines()
                    .firstOrNull { it.trim().endsWith("linux-arm64.tar.xz") }
                    ?: throw IOException("Node.js ARM64 archive not listed")
                val parts = line.trim().split(Regex("\\s+"))
                val tmp = File(dl, "node.tar.xz.part")
                Downloader.download(listOf("$base/${parts[1]}"), tmp, "Node.js", log)
                val md = MessageDigest.getInstance("SHA-256")
                FileInputStream(tmp).use { ins ->
                    val buf = ByteArray(64 * 1024)
                    while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) }
                }
                val actual = md.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(parts[0], ignoreCase = true)) { tmp.delete(); throw IOException("Node.js checksum mismatch") }
                tmp.renameTo(node)
            }
        } catch (e: Exception) {
            log("Node.js prefetch failed (${e.message}); the install script will try again itself")
        }
        try {
            val cs = File(dl, "code-server.tar.gz")
            if (!cs.exists()) {
                IdeState.set(IdeState.Phase.SETUP, "Downloading code-server (VS Code)")
                val loc = Downloader.redirectTarget("https://github.com/coder/code-server/releases/latest")
                    ?: throw IOException("could not find latest code-server version")
                val tag = loc.substringAfterLast("/")            // e.g. v4.96.4
                val ver = tag.removePrefix("v")
                val url = "https://github.com/coder/code-server/releases/download/$tag/code-server-$ver-linux-arm64.tar.gz"
                val tmp = File(dl, "code-server.tar.gz.part")
                Downloader.download(listOf(url), tmp, "code-server $ver", log)
                tmp.renameTo(cs)
            }
        } catch (e: Exception) {
            log("code-server prefetch failed (${e.message}); the install script will try again itself")
        }
    }

    // ---------------------------------------------------------------- extract

    private fun openTar(counter: CountingStream): java.io.InputStream {
        val bin = BufferedInputStream(counter, 1 shl 16)
        bin.mark(8)
        val magic = ByteArray(2)
        val n = bin.read(magic)
        bin.reset()
        return if (n == 2 && magic[0] == 0x1f.toByte() && magic[1] == 0x8b.toByte())
            GzipCompressorInputStream(bin)
        else XZCompressorInputStream(bin)
    }

    private fun extract(tarball: File, dest: File) {
        val rootPath = dest.toPath().toAbsolutePath().normalize()
        val total = tarball.length().coerceAtLeast(1)
        val counter = CountingStream(FileInputStream(tarball))
        val t0 = System.nanoTime()
        var lastPub = 0L
        var count = 0
        IdeState.setProgress(0, "Unpacking Debian\nStarting…")
        TarArchiveInputStream(openTar(counter)).use { tar ->
            while (true) {
                val e = tar.nextTarEntry ?: break
                val name = e.name.removePrefix("./").trimStart('/')
                if (name.isEmpty() || name == ".") continue
                val target = rootPath.resolve(name).normalize()
                if (!target.startsWith(rootPath)) continue
                val f = target.toFile()
                val mode = e.mode and 0xFFF

                when {
                    e.isDirectory -> {
                        f.mkdirs()
                        Os.chmod(f.path, mode or 0x1C0) // owner rwx
                    }
                    e.isSymbolicLink -> {
                        f.parentFile?.mkdirs()
                        Files.deleteIfExists(target)
                        Os.symlink(e.linkName, f.path)
                    }
                    e.isLink -> { // hard link: copy the already extracted target
                        f.parentFile?.mkdirs()
                        val src = rootPath.resolve(e.linkName.removePrefix("./")).normalize().toFile()
                        Files.deleteIfExists(target)
                        src.copyTo(f, overwrite = true)
                        Os.chmod(f.path, mode or 0x180)
                    }
                    e.isFile -> {
                        f.parentFile?.mkdirs()
                        Files.deleteIfExists(target)
                        FileOutputStream(f).use { out -> tar.copyTo(out) }
                        Os.chmod(f.path, mode or 0x180) // owner rw
                    }
                    else -> { /* devices, fifos: skipped */ }
                }
                count++
                val now = System.nanoTime()
                if (now - lastPub > 400_000_000L) {
                    lastPub = now
                    val done = counter.count
                    val pct = (done * 100 / total).toInt().coerceIn(0, 99)
                    val rate = done / ((now - t0) / 1e9)
                    val left = if (rate > 1024) ((total - done) / rate).toLong() else -1L
                    val etaTxt = if (left >= 0) " · ~${Downloader.eta(left)} left" else ""
                    IdeState.setProgress(pct, "Unpacking Debian\n$pct% · $count files$etaTxt")
                }
            }
        }
        IdeState.setProgress(100, "Unpacking Debian\n100% · $count files")
        log("Extracted $count entries")
    }

    private fun deleteTree(dir: File) {
        val p: Path = dir.toPath()
        if (!Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(p, object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file); return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(d: Path, exc: IOException?): FileVisitResult {
                Files.delete(d); return FileVisitResult.CONTINUE
            }
        })
    }

    // ---------------------------------------------------------------- configure

    private fun write(rel: String, text: String) {
        val f = File(root, rel)
        f.parentFile?.mkdirs()
        Files.deleteIfExists(f.toPath())
        f.writeText(text)
    }

    private fun configure() {
        write("etc/resolv.conf", "nameserver 1.1.1.1\nnameserver 8.8.8.8\n")
        write("etc/hosts", "127.0.0.1 localhost\n::1 localhost ip6-localhost\n")
        write("etc/hostname", "vscoderoid\n")
        write(
            "etc/apt/apt.conf.d/99vscoderoid",
            "APT::Sandbox::User \"root\";\nAcquire::Retries \"3\";\nAPT::Install-Recommends \"false\";\nDPkg::Post-Invoke { \"sh /opt/vscoderoid/fix-perms.sh\"; };\n"
        )
        write("etc/dpkg/dpkg.cfg.d/99vscoderoid", "force-unsafe-io\n")
        write("etc/pip.conf", "[global]\nbreak-system-packages = true\n")
        for (d in listOf("workspace", "sdcard", "storage", "tmp", "root", "opt/vscoderoid", "var/lib/vscoderoid", "root/.config/code-server")) {
            File(root, d).mkdirs()
        }
        Os.chmod(File(root, "tmp").path, 0x1FF or 0x200) // 1777
    }

    /** Copies bundled scripts into Debian on every start so app updates refresh them. */
    fun installScripts() {
        val dir = File(root, "opt/vscoderoid").apply { mkdirs() }
        for (name in c.assets.list("scripts").orEmpty()) {
            val text = c.assets.open("scripts/$name").bufferedReader().readText().replace("\r\n", "\n")
            val f = File(dir, name)
            f.writeText(text)
            Os.chmod(f.path, 0x1ED) // 755
        }
        // login shells also pick up PATH helpers
        val bashrc = c.assets.open("scripts/bashrc.sh").bufferedReader().readText()
        File(root, "root/.bashrc").writeText(bashrc)
        // refresh the apt hook on every start so existing installs get it too
        File(root, "etc/apt/apt.conf.d/99vscoderoid").writeText(
            "APT::Sandbox::User \"root\";\nAcquire::Retries \"3\";\nAPT::Install-Recommends \"false\";\n" +
                "DPkg::Post-Invoke { \"sh /opt/vscoderoid/fix-perms.sh\"; };\n"
        )
    }
}
