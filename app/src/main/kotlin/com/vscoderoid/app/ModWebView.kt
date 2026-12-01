package com.vscoderoid.app

import android.content.Context
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.webkit.WebView
import org.json.JSONObject
import java.util.Locale

/**
 * WebView that owns the sticky Ctrl / Alt / Shift state of the on-screen key bar and applies it to
 * characters that arrive from the Android soft keyboard (which normally sends plain text, not key events).
 */
class ModWebView(context: Context) : WebView(context) {

    var ctrl = false
    var alt = false
    var shift = false
    var onModsChanged: (() -> Unit)? = null

    fun anyMod() = ctrl || alt || shift

    fun metaState(extraCtrl: Boolean = false): Int {
        var m = 0
        if (ctrl || extraCtrl) m = m or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (alt) m = m or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        if (shift) m = m or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        return m
    }

    fun clearMods() {
        if (anyMod()) {
            ctrl = false; alt = false; shift = false
            onModsChanged?.invoke()
        }
    }

    fun fireKey(code: Int, meta: Int) {
        val chord = (meta and (KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON)) != 0
        val fkey = code in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12
        // Android drops many synthetic chords before VS Code sees them: send those to the page itself.
        if ((chord || fkey) && sendJsKey(code, meta)) return
        val t = SystemClock.uptimeMillis()
        dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
        dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
    }

    private fun domKey(kc: Int, shift: Boolean): Triple<String, String, Int>? = when (kc) {
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> {
            val l = 'a' + (kc - KeyEvent.KEYCODE_A)
            Triple(if (shift) l.uppercase() else l.toString(), "Key" + l.uppercase(), 65 + (kc - KeyEvent.KEYCODE_A))
        }
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
            val d = kc - KeyEvent.KEYCODE_0
            Triple(d.toString(), "Digit$d", 48 + d)
        }
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> {
            val n = kc - KeyEvent.KEYCODE_F1 + 1
            Triple("F$n", "F$n", 111 + n)
        }
        KeyEvent.KEYCODE_GRAVE -> Triple("`", "Backquote", 192)
        KeyEvent.KEYCODE_MINUS -> Triple("-", "Minus", 189)
        KeyEvent.KEYCODE_EQUALS -> Triple("=", "Equal", 187)
        KeyEvent.KEYCODE_LEFT_BRACKET -> Triple("[", "BracketLeft", 219)
        KeyEvent.KEYCODE_RIGHT_BRACKET -> Triple("]", "BracketRight", 221)
        KeyEvent.KEYCODE_BACKSLASH -> Triple("\\", "Backslash", 220)
        KeyEvent.KEYCODE_SEMICOLON -> Triple(";", "Semicolon", 186)
        KeyEvent.KEYCODE_APOSTROPHE -> Triple("'", "Quote", 222)
        KeyEvent.KEYCODE_COMMA -> Triple(",", "Comma", 188)
        KeyEvent.KEYCODE_PERIOD -> Triple(".", "Period", 190)
        KeyEvent.KEYCODE_SLASH -> Triple("/", "Slash", 191)
        KeyEvent.KEYCODE_SPACE -> Triple(" ", "Space", 32)
        KeyEvent.KEYCODE_ENTER -> Triple("Enter", "Enter", 13)
        KeyEvent.KEYCODE_TAB -> Triple("Tab", "Tab", 9)
        KeyEvent.KEYCODE_ESCAPE -> Triple("Escape", "Escape", 27)
        KeyEvent.KEYCODE_DEL -> Triple("Backspace", "Backspace", 8)
        KeyEvent.KEYCODE_FORWARD_DEL -> Triple("Delete", "Delete", 46)
        KeyEvent.KEYCODE_DPAD_LEFT -> Triple("ArrowLeft", "ArrowLeft", 37)
        KeyEvent.KEYCODE_DPAD_UP -> Triple("ArrowUp", "ArrowUp", 38)
        KeyEvent.KEYCODE_DPAD_RIGHT -> Triple("ArrowRight", "ArrowRight", 39)
        KeyEvent.KEYCODE_DPAD_DOWN -> Triple("ArrowDown", "ArrowDown", 40)
        KeyEvent.KEYCODE_MOVE_HOME -> Triple("Home", "Home", 36)
        KeyEvent.KEYCODE_MOVE_END -> Triple("End", "End", 35)
        KeyEvent.KEYCODE_PAGE_UP -> Triple("PageUp", "PageUp", 33)
        KeyEvent.KEYCODE_PAGE_DOWN -> Triple("PageDown", "PageDown", 34)
        else -> null
    }

    /** Dispatches a keydown/keyup pair (all latched modifiers together) to the focused element in the page. */
    private fun sendJsKey(code: Int, meta: Int): Boolean {
        val shift = (meta and KeyEvent.META_SHIFT_ON) != 0
        val ctrl = (meta and KeyEvent.META_CTRL_ON) != 0
        val alt = (meta and KeyEvent.META_ALT_ON) != 0
        val k = domKey(code, shift) ?: return false
        val js = String.format(
            Locale.US,
            "(function(){var t=document.activeElement||document.body;" +
                "var o={key:%s,code:%s,keyCode:%d,which:%d,ctrlKey:%b,shiftKey:%b,altKey:%b,metaKey:false," +
                "bubbles:true,cancelable:true,composed:true};" +
                "t.dispatchEvent(new KeyboardEvent('keydown',o));t.dispatchEvent(new KeyboardEvent('keyup',o));})();",
            JSONObject.quote(k.first), JSONObject.quote(k.second), k.third, k.third, ctrl, shift, alt
        )
        evaluateJavascript(js, null)
        return true
    }

    /** A key bar key: sends the key with the latched modifiers, then releases them. */
    fun sendKey(code: Int) { fireKey(code, metaState()); clearMods() }

    /** A key bar macro such as Ctrl+S. */
    fun sendCombo(code: Int) { fireKey(code, metaState(extraCtrl = true)); clearMods() }

    /** A symbol key: plain character, or character with the latched modifiers. */
    fun sendChar(ch: Char) {
        if (anyMod() && applyModifiersToChar(ch)) return
        val events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(charArrayOf(ch))
        events?.forEach { dispatchKeyEvent(it) }
    }

    private fun isModifierKey(code: Int) = code in intArrayOf(
        KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_CTRL_LEFT,
        KeyEvent.KEYCODE_CTRL_RIGHT, KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT,
        KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT, KeyEvent.KEYCODE_CAPS_LOCK
    )

    /** Turns a typed character into a real key event that carries Ctrl / Alt / Shift. */
    private fun applyModifiersToChar(ch: Char): Boolean {
        val events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(charArrayOf(ch)) ?: return false
        val main = events.firstOrNull { it.action == KeyEvent.ACTION_DOWN && !isModifierKey(it.keyCode) } ?: return false
        var meta = metaState()
        if ((main.metaState and KeyEvent.META_SHIFT_ON) != 0 || ch.isUpperCase()) {
            meta = meta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        }
        fireKey(main.keyCode, meta)
        clearMods()
        return true
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val base = super.onCreateInputConnection(outAttrs) ?: return null
        return object : InputConnectionWrapper(base, true) {
            private var swallowUp = -1

            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                if (anyMod() && text != null && text.length == 1 && applyModifiersToChar(text[0])) return true
                return super.commitText(text, newCursorPosition)
            }

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                if (anyMod() && text != null && text.length == 1 && applyModifiersToChar(text[0])) return true
                return super.setComposingText(text, newCursorPosition)
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (anyMod() && event.action == KeyEvent.ACTION_DOWN && !isModifierKey(event.keyCode)) {
                    swallowUp = event.keyCode
                    fireKey(event.keyCode, event.metaState or metaState())
                    clearMods()
                    return true
                }
                if (event.action == KeyEvent.ACTION_UP && event.keyCode == swallowUp) {
                    swallowUp = -1
                    return true
                }
                return super.sendKeyEvent(event)
            }
        }
    }
}
