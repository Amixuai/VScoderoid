package com.vscoderoid.app

import android.content.Context
import android.system.Os
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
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

        val tarball = File(c.filesDir, "rootfs.tar.xz")
        IdeState.set(IdeState.Phase.SETUP, "Downloading Debian 13 (ARM64)")
        download(Env.ROOTFS_URL, tarball)
        verify(tarball)

        IdeState.set(IdeState.Phase.SETUP, "Unpacking Debian")
        deleteTree(root)
        root.mkdirs()
        extract(tarball, root)
        configure()
        installScripts()
        doneFlag.writeText("ok")
        tarball.delete()
        log("Debian rootfs ready")
    }

    // ---------------------------------------------------------------- download / verify

    private fun download(url: String, dest: File) {
        var last: Exception? = null
        repeat(3) {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 20_000
                conn.readTimeout = 30_000
                conn.instanceFollowRedirects = true
                val total = conn.contentLengthLong
                conn.inputStream.use { ins ->
                    FileOutputStream(dest).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastShown = 0L
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (done - lastShown > 1_000_000) {
                                lastShown = done
                                val mb = done / 1_000_000
                                IdeState.setDetail(if (total > 0) "$mb / ${total / 1_000_000} MB" else "$mb MB")
                            }
                        }
                    }
                }
                return
            } catch (e: Exception) {
                last = e
                log("Download attempt failed: ${e.message}")
                Thread.sleep(3000)
            }
        }
        throw IOException("Could not download $url (${last?.message}). Check internet and retry.")
    }

    private fun verify(f: File) {
        val expected = try {
            val conn = URL(Env.ROOTFS_URL + ".sha256").openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000; conn.readTimeout = 15_000
            conn.inputStream.bufferedReader().readText().trim().split(Regex("\\s+")).firstOrNull()
        } catch (e: Exception) { null }

        if (expected.isNullOrEmpty()) {
            log("WARNING: SHA-256 file for the rootfs could not be fetched; continuing without checksum verification")
            return
        }
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(f).use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        val actual = md.digest().joinToString("") { "%02x".format(it) }
        if (!actual.equals(expected, ignoreCase = true)) {
            f.delete()
            throw IOException("Rootfs checksum mismatch; download deleted. Retry.")
        }
        log("Rootfs SHA-256 verified")
    }

    // ---------------------------------------------------------------- extract

    private fun extract(tarball: File, dest: File) {
        val rootPath = dest.toPath().toAbsolutePath().normalize()
        var count = 0
        TarArchiveInputStream(
            XZCompressorInputStream(BufferedInputStream(FileInputStream(tarball), 1 shl 16))
        ).use { tar ->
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
                if (count % 500 == 0) IdeState.setDetail("$count files")
            }
        }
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
            "APT::Sandbox::User \"root\";\nAcquire::Retries \"3\";\nAPT::Install-Recommends \"false\";\n"
        )
        write("etc/dpkg/dpkg.cfg.d/99vscoderoid", "force-unsafe-io\n")
        write("etc/pip.conf", "[global]\nbreak-system-packages = true\n")
        for (d in listOf("workspace", "tmp", "root", "opt/vscoderoid", "var/lib/vscoderoid", "root/.config/code-server")) {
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
    }
}
