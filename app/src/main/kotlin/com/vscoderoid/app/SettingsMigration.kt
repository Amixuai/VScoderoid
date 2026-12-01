package com.vscoderoid.app

import android.content.Context
import java.io.File
import java.nio.file.Files

/**
 * Editor settings live only in the app's private Linux storage. Older builds linked settings.json and
 * keybindings.json into the public workspace, which breaks on shared storage; turn those links back into real files.
 */
object SettingsMigration {
    fun run(c: Context) {
        val user = File(Env.rootfs(c), "root/.local/share/code-server/User").apply { mkdirs() }
        for (name in listOf("settings.json", "keybindings.json")) {
            val f = File(user, name)
            if (Files.isSymbolicLink(f.toPath())) {
                val target = try { Files.readSymbolicLink(f.toPath()).toString() } catch (e: Exception) { "" }
                val host = if (target.startsWith("/workspace/")) File(Env.workspace(), target.removePrefix("/workspace/")) else File(target)
                val text = try { if (host.isFile) host.readText() else "" } catch (e: Exception) { "" }
                Files.delete(f.toPath())
                f.writeText(if (text.isNotBlank()) text else if (name == "keybindings.json") "[]\n" else "{\n}\n")
            }
        }
        val s = File(user, "settings.json")
        var t = if (s.isFile) s.readText() else "{\n}\n"
        val add = ArrayList<String>()
        if (!t.contains("workbench.colorTheme")) add.add("\"workbench.colorTheme\": \"Dark+\"")
        if (!t.contains("window.autoDetectColorScheme")) add.add("\"window.autoDetectColorScheme\": false")
        if (add.isNotEmpty() || !s.isFile) {
            if (add.isNotEmpty()) t = insert(t, add)
            s.writeText(t)
        }
    }

    private fun insert(text: String, lines: List<String>): String {
        val i = text.indexOf('{')
        if (i < 0) return "{\n  " + lines.joinToString(",\n  ") + "\n}\n"
        val rest = text.substring(i + 1)
        val hasOther = !rest.trimStart().startsWith("}")
        return text.substring(0, i + 1) + "\n  " + lines.joinToString(",\n  ") + (if (hasOther) "," else "") + rest
    }
}
