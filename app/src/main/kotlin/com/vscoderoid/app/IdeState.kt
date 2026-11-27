package com.vscoderoid.app

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/** Tiny observable state shared between IdeService and MainActivity. */
object IdeState {
    enum class Phase { IDLE, SETUP, STARTING, READY, ERROR }

    @Volatile var phase = Phase.IDLE
        private set
    @Volatile var message = ""
        private set
    @Volatile var detail = ""
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun set(p: Phase, msg: String = message, det: String = "") {
        phase = p; message = msg; detail = det
        fire()
    }

    fun setDetail(det: String) {
        detail = det
        fire()
    }

    private fun fire() { main.post { listeners.forEach { it() } } }
    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
}
