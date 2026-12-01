package com.vscoderoid.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Lets Linux tools work on a folder the app can only reach through Android's folder picker (no storage permission).
 * The folder is copied into a private mirror (a normal filesystem: symlinks and exec bits work) and every change is
 * written back to the picked folder. Dependency folders (node_modules, .venv, ...) stay in the mirror only.
 */
class SafMirror(private val c: Context, val id: String, val tree: Uri) {
    private class Rec(var docId: String, val isDir: Boolean, var size: Long, var mtime: Long, var rSize: Long, var rMtime: Long)
    private class Child(val docId: String, val name: String, val isDir: Boolean, val size: Long, val mtime: Long)

    companion object {
        val EXCLUDE = setOf("node_modules", ".venv", "venv", "__pycache__", "target", "build", ".gradle", ".cache")
    }

    private val resolver = c.contentResolver
    val dir = File(Env.mirrors(c), id)
    private val idxFile = File(Env.mirrors(c), "$id.idx")
    private val idx = LinkedHashMap<String, Rec>()
    private val rootDocId = DocumentsContract.getTreeDocumentId(tree)
    private val lock = Any()

    init {
        if (idxFile.exists()) idxFile.forEachLine { l ->
            val p = l.split('\t')
            if (p.size >= 7) idx[p[0]] = Rec(p[1], p[2] == "1", p[3].toLong(), p[4].toLong(), p[5].toLong(), p[6].toLong())
        }
    }

    private fun save() {
        idxFile.writeText(idx.entries.joinToString("\n") { (k, r) ->
            listOf(k, r.docId, if (r.isDir) "1" else "0", r.size, r.mtime, r.rSize, r.rMtime).joinToString("\t")
        })
    }

    private fun docUri(docId: String) = DocumentsContract.buildDocumentUriUsingTree(tree, docId)

    private fun children(parentDocId: String): List<Child> {
        val out = ArrayList<Child>()
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
        resolver.query(
            uri,
            arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED),
            null, null, null
        )?.use { cur ->
            while (cur.moveToNext()) {
                out.add(Child(cur.getString(0), cur.getString(1) ?: continue, cur.getString(2) == Document.MIME_TYPE_DIR, cur.getLong(3), cur.getLong(4)))
            }
        }
        return out
    }

    private fun statRemote(docId: String): Pair<Long, Long> {
        try {
            resolver.query(docUri(docId), arrayOf(Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED), null, null, null)?.use {
                if (it.moveToFirst()) return Pair(it.getLong(0), it.getLong(1))
            }
        } catch (e: Exception) { }
        return Pair(0L, 0L)
    }

    private fun copyDown(ch: Child, lf: File): Boolean {
        return try {
            lf.parentFile?.mkdirs()
            val ins = resolver.openInputStream(docUri(ch.docId)) ?: return false
            ins.use { i -> FileOutputStream(lf).use { o -> i.copyTo(o) } }
            if (ch.mtime > 0) lf.setLastModified(ch.mtime)
            true
        } catch (e: Exception) { false }
    }

    private fun mimeFor(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    private fun badName(n: String) = n.contains('\t') || n.contains('\n')

    /** Remote -> mirror. Local edits always win; a changed remote copy is kept beside it as name.remote. */
    fun pull(): Int = synchronized(lock) {
        dir.mkdirs()
        var n = 0
        val seen = HashSet<String>()
        fun walk(parentId: String, rel: String, local: File) {
            for (ch in children(parentId)) {
                if (badName(ch.name) || (ch.isDir && ch.name in EXCLUDE)) continue
                val r = if (rel.isEmpty()) ch.name else "$rel/${ch.name}"
                val lf = File(local, ch.name)
                seen.add(r)
                if (ch.isDir) {
                    lf.mkdirs()
                    val rec = idx[r]
                    if (rec == null) idx[r] = Rec(ch.docId, true, 0, 0, 0, 0) else rec.docId = ch.docId
                    walk(ch.docId, r, lf)
                } else {
                    val rec = idx[r]
                    val localSame = rec != null && lf.exists() && lf.length() == rec.size && lf.lastModified() == rec.mtime
                    val remoteNew = rec == null || ch.size != rec.rSize || ch.mtime != rec.rMtime
                    if (!lf.exists() || (remoteNew && (rec == null || localSame))) {
                        if (copyDown(ch, lf)) {
                            idx[r] = Rec(ch.docId, false, lf.length(), lf.lastModified(), ch.size, ch.mtime); n++
                        }
                    } else if (remoteNew) {
                        if (copyDown(ch, File(local, ch.name + ".remote"))) {
                            rec!!.rSize = ch.size; rec.rMtime = ch.mtime; n++
                        }
                    }
                }
            }
        }
        walk(rootDocId, "", dir)
        for (r in idx.keys.toList()) {                       // removed in the picked folder
            val rec = idx[r] ?: continue
            if (r in seen || rec.isDir) continue
            val lf = File(dir, r)
            if (lf.exists() && lf.length() == rec.size && lf.lastModified() == rec.mtime) lf.delete()
            idx.remove(r); n++
        }
        for (r in idx.keys.toList().sortedByDescending { it.length }) {
            val rec = idx[r] ?: continue
            if (rec.isDir && r !in seen) { File(dir, r).delete(); idx.remove(r) }
        }
        save()
        n
    }

    /** Mirror -> picked folder: new files, edits and deletions. */
    fun push(): Int = synchronized(lock) {
        if (!dir.isDirectory || dir.listFiles() == null) return@synchronized 0
        var n = 0
        val present = HashSet<String>()
        fun walk(local: File, rel: String, parentDocId: String) {
            for (f in local.listFiles() ?: return) {
                val name = f.name
                if (badName(name) || (f.isDirectory && name in EXCLUDE)) continue
                val r = if (rel.isEmpty()) name else "$rel/$name"
                present.add(r)
                try {
                    if (f.isDirectory) {
                        var rec = idx[r]
                        if (rec == null) {
                            val u = DocumentsContract.createDocument(resolver, docUri(parentDocId), Document.MIME_TYPE_DIR, name) ?: continue
                            rec = Rec(DocumentsContract.getDocumentId(u), true, 0, 0, 0, 0); idx[r] = rec; n++
                        }
                        walk(f, r, rec.docId)
                    } else {
                        val rec = idx[r]
                        if (rec != null && !rec.isDir && f.length() == rec.size && f.lastModified() == rec.mtime) continue
                        val docId = rec?.docId ?: run {
                            val u = DocumentsContract.createDocument(resolver, docUri(parentDocId), mimeFor(name), name) ?: return@run null
                            DocumentsContract.getDocumentId(u)
                        } ?: continue
                        val out = resolver.openOutputStream(docUri(docId), "wt") ?: continue
                        out.use { o -> FileInputStream(f).use { it.copyTo(o) } }
                        val st = statRemote(docId)
                        idx[r] = Rec(docId, false, f.length(), f.lastModified(), st.first, st.second); n++
                    }
                } catch (e: Exception) { /* leave this file for the next round */ }
            }
        }
        walk(dir, "", rootDocId)
        val gone = idx.keys.filter { it !in present }
        // never wipe the picked folder because the mirror looked empty
        if (!(present.isEmpty() && idx.size > 5)) {
            for (r in gone.sortedByDescending { it.length }) {
                val rec = idx[r] ?: continue
                try { DocumentsContract.deleteDocument(resolver, docUri(rec.docId)) } catch (e: Exception) { }
                idx.remove(r); n++
            }
        }
        if (n > 0) save()
        n
    }
}

/** The list of mirrored folders and the periodic sync entry points. */
object SafMirrors {
    private val cache = HashMap<String, SafMirror>()

    private fun registry(c: Context) = File(Env.mirrors(c), "registry.txt")

    private fun nameOf(tree: Uri): String =
        DocumentsContract.getTreeDocumentId(tree).substringAfterLast('/').substringAfterLast(':').ifEmpty { "storage" }

    fun idFor(tree: Uri): String =
        nameOf(tree).replace(Regex("[^A-Za-z0-9._-]"), "_").take(24) + "-" + Integer.toHexString(tree.toString().hashCode()).takeLast(4)

    private fun entries(c: Context): List<Pair<String, Uri>> =
        registry(c).takeIf { it.exists() }?.readLines()?.mapNotNull { l ->
            val p = l.split('\t'); if (p.size == 2) p[0] to Uri.parse(p[1]) else null
        } ?: emptyList()

    @Synchronized
    private fun mirror(c: Context, id: String, tree: Uri): SafMirror = cache.getOrPut(id) { SafMirror(c, id, tree) }

    /** Copies the picked folder into the app (first time) or refreshes it, and returns the mirror. */
    fun open(c: Context, tree: Uri): SafMirror {
        try {
            c.contentResolver.takePersistableUriPermission(
                tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (e: Exception) { }
        val id = idFor(tree)
        if (entries(c).none { it.first == id }) registry(c).appendText("$id\t$tree\n")
        val m = mirror(c, id, tree)
        m.push(); m.pull()
        return m
    }

    fun pushAll(c: Context) { for ((id, u) in entries(c)) mirror(c, id, u).push() }
    fun pullAll(c: Context) { for ((id, u) in entries(c)) mirror(c, id, u).let { it.push(); it.pull() } }
}
