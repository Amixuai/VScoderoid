package com.vscoderoid.app

import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Counts bytes read; used for unpack progress. */
class CountingStream(ins: InputStream) : FilterInputStream(ins) {
    @Volatile var count = 0L
    override fun read(): Int { val b = super.read(); if (b >= 0) count++; return b }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b, off, len); if (n > 0) count += n; return n
    }
}

object Downloader {
    fun mb(bytes: Long): String = String.format(Locale.US, "%.1f", bytes / 1048576.0)

    fun eta(sec: Long): String = when {
        sec < 60 -> "${sec}s"
        sec < 3600 -> "${sec / 60}m ${sec % 60}s"
        else -> "${sec / 3600}h ${(sec % 3600) / 60}m"
    }

    /** Tries each URL (2 attempts each). Publishes MB, MB/s and ETA to IdeState while downloading. */
    fun download(urls: List<String>, dest: File, label: String, log: (String) -> Unit) {
        var lastErr = ""
        for (url in urls) {
            repeat(2) {
                try {
                    fetch(url, dest, label)
                    log("Downloaded $label from $url")
                    return
                } catch (e: Exception) {
                    lastErr = "$url -> ${e.message}"
                    log("Download failed: $lastErr")
                    Thread.sleep(2000)
                }
            }
        }
        throw IOException("Could not download $label. Last error: $lastErr")
    }

    private fun fetch(url: String, dest: File, label: String) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "Vscoderoid/1.0")
        val code = conn.responseCode
        if (code != 200) throw IOException("HTTP $code")
        val total = conn.contentLengthLong

        var done = 0L
        var lastB = 0L
        var lastT = System.nanoTime()
        var speed = 0.0 // bytes per second, smoothed
        IdeState.setProgress(if (total > 0) 0 else IdeState.INDET, "$label\nStarting…")

        conn.inputStream.use { ins ->
            FileOutputStream(dest).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    val now = System.nanoTime()
                    if (now - lastT >= 500_000_000L) {
                        val inst = (done - lastB) / ((now - lastT) / 1e9)
                        speed = if (speed == 0.0) inst else speed * 0.7 + inst * 0.3
                        lastT = now; lastB = done
                        val speedTxt = String.format(Locale.US, "%.1f MB/s", speed / 1048576.0)
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt().coerceIn(0, 100)
                            val left = if (speed > 1024) ((total - done) / speed).toLong() else -1L
                            val etaTxt = if (left >= 0) " · ~${eta(left)} left" else ""
                            IdeState.setProgress(pct, "$label\n${mb(done)} / ${mb(total)} MB · $speedTxt$etaTxt")
                        } else {
                            IdeState.setProgress(IdeState.INDET, "$label\n${mb(done)} MB · $speedTxt")
                        }
                    }
                }
            }
        }
        if (total > 0 && done != total) throw IOException("incomplete download ($done of $total bytes)")
    }

    fun httpText(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 20_000
        conn.setRequestProperty("User-Agent", "Vscoderoid/1.0")
        if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode} for $url")
        return conn.inputStream.bufferedReader().readText()
    }

    /** Returns the redirect target (Location header) of [url] without following it. */
    fun redirectTarget(url: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 15_000; conn.readTimeout = 15_000
        conn.setRequestProperty("User-Agent", "Vscoderoid/1.0")
        return try { conn.getHeaderField("Location") } finally { conn.disconnect() }
    }
}
