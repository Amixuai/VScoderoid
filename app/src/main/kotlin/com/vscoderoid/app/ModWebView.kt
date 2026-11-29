package com.vscoderoid.app

import android.content.Context
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.webkit.WebView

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
        val t = SystemClock.uptimeMillis()
        dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, meta))
        dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, meta))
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
