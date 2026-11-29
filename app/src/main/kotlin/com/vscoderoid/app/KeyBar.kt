package com.vscoderoid.app

import android.content.Context
import android.graphics.Color
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.ceil
import kotlin.math.floor

/** Horizontal scroll view that snaps to whole pages. */
class PagerScroll(context: Context) : HorizontalScrollView(context) {
    var pageWidth = 0
    var pageCount = 1
    var onPage: ((Int) -> Unit)? = null
    private var flung = false

    init { isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER }

    fun currentPage(): Int = if (pageWidth > 0) ((scrollX + pageWidth / 2) / pageWidth).coerceIn(0, pageCount - 1) else 0

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        onPage?.invoke(currentPage())
    }

    override fun fling(velocityX: Int) {
        if (pageWidth <= 0) { super.fling(velocityX); return }
        flung = true
        val cur = scrollX / pageWidth.toFloat()
        val target = if (velocityX > 0) floor(cur).toInt() + 1 else ceil(cur).toInt() - 1
        smoothScrollTo(target.coerceIn(0, pageCount - 1) * pageWidth, 0)
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val r = super.onTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (!flung && pageWidth > 0) smoothScrollTo(currentPage() * pageWidth, 0)
            flung = false
        }
        return r
    }
}

/**
 * Six swipeable pages of coding keys with page dots:
 * 1 core + arrows, 2 punctuation, 3 brackets/operators, 4 F1-F8, 5 F9-F12 + Home/End/PgUp/PgDn, 6 VS Code macros.
 */
class KeyBar(context: Context, private val web: ModWebView) : LinearLayout(context) {

    private val bg = Color.parseColor("#2D2D30")
    private val accent = Color.parseColor("#3B9CFF")
    private val scroller = PagerScroll(context)
    private val pagesRow = LinearLayout(context)
    private val pages = ArrayList<LinearLayout>()
    private val dots = ArrayList<TextView>()
    private var ctrlBtn: Button? = null
    private var altBtn: Button? = null
    private var shiftBtn: Button? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    init {
        orientation = VERTICAL
        setBackgroundColor(bg)

        pagesRow.orientation = HORIZONTAL
        scroller.addView(pagesRow, LayoutParams(-2, -2))
        addView(scroller, LayoutParams(-1, dp(46)))

        val dotRow = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = android.view.Gravity.CENTER }
        addView(dotRow, LayoutParams(-1, dp(12)))

        page("Esc" to { web.sendKey(KeyEvent.KEYCODE_ESCAPE) },
             "Tab" to { web.sendKey(KeyEvent.KEYCODE_TAB) },
             "Ctrl" to { web.ctrl = !web.ctrl; refreshMods() },
             "Alt" to { web.alt = !web.alt; refreshMods() },
             "Shift" to { web.shift = !web.shift; refreshMods() },
             "←" to { web.sendKey(KeyEvent.KEYCODE_DPAD_LEFT) },
             "↓" to { web.sendKey(KeyEvent.KEYCODE_DPAD_DOWN) },
             "↑" to { web.sendKey(KeyEvent.KEYCODE_DPAD_UP) },
             "→" to { web.sendKey(KeyEvent.KEYCODE_DPAD_RIGHT) })
        page(*";:\"/|`&_".map { c -> c.toString() to { web.sendChar(c) } }.toTypedArray())
        page(*"[]<>=!#@".map { c -> c.toString() to { web.sendChar(c) } }.toTypedArray())
        page(*(1..8).map { i -> "F$i" to { web.sendKey(KeyEvent.KEYCODE_F1 + i - 1) } }.toTypedArray())
        page("F9" to { web.sendKey(KeyEvent.KEYCODE_F9) },
             "F10" to { web.sendKey(KeyEvent.KEYCODE_F10) },
             "F11" to { web.sendKey(KeyEvent.KEYCODE_F11) },
             "F12" to { web.sendKey(KeyEvent.KEYCODE_F12) },
             "Home" to { web.sendKey(KeyEvent.KEYCODE_MOVE_HOME) },
             "End" to { web.sendKey(KeyEvent.KEYCODE_MOVE_END) },
             "PgUp" to { web.sendKey(KeyEvent.KEYCODE_PAGE_UP) },
             "PgDn" to { web.sendKey(KeyEvent.KEYCODE_PAGE_DOWN) })
        page("F1" to { web.sendKey(KeyEvent.KEYCODE_F1) },            // Command Palette
             "^P" to { web.sendCombo(KeyEvent.KEYCODE_P) },           // Quick Open
             "^`" to { web.sendCombo(KeyEvent.KEYCODE_GRAVE) },       // Toggle Terminal
             "^B" to { web.sendCombo(KeyEvent.KEYCODE_B) },           // Toggle Sidebar
             "^J" to { web.sendCombo(KeyEvent.KEYCODE_J) },           // Toggle Panel
             "^S" to { web.sendCombo(KeyEvent.KEYCODE_S) })           // Save

        scroller.pageCount = pages.size
        for (i in pages.indices) {
            val d = TextView(context).apply { text = "●"; textSize = 8f; setPadding(dp(4), 0, dp(4), 0) }
            dots.add(d); dotRow.addView(d)
        }
        scroller.onPage = { p -> showDot(p) }
        showDot(0)

        // each page is exactly as wide as the bar
        addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val w = r - l
            if (w > 0 && w != scroller.pageWidth) {
                scroller.pageWidth = w
                for (p in pages) p.layoutParams = LayoutParams(w, -1)
                scroller.post { scroller.scrollTo(scroller.currentPage() * w, 0) }
            }
        }
        web.onModsChanged = { post { refreshMods() } }
        visibility = View.GONE
    }

    private fun page(vararg items: Pair<String, () -> Unit>) {
        val p = LinearLayout(context).apply { orientation = HORIZONTAL; setBackgroundColor(bg) }
        for ((label, action) in items) {
            val b = Button(context).apply {
                text = label; isAllCaps = false; textSize = 14f
                setTextColor(Color.WHITE); setBackgroundColor(bg)
                minWidth = 0; minimumWidth = 0; minHeight = dp(40); minimumHeight = dp(40)
                setPadding(0, 0, 0, 0)
                isFocusable = false; isFocusableInTouchMode = false // keep focus (and keyboard) on the editor
                stateListAnimator = null
                setOnClickListener { action() }
            }
            when (label) { "Ctrl" -> ctrlBtn = b; "Alt" -> altBtn = b; "Shift" -> shiftBtn = b }
            p.addView(b, LayoutParams(0, -1, 1f))
        }
        pages.add(p)
        pagesRow.addView(p, LayoutParams(resources.displayMetrics.widthPixels, -1))
    }

    private fun showDot(active: Int) {
        for ((i, d) in dots.withIndex()) d.setTextColor(if (i == active) accent else Color.parseColor("#666666"))
    }

    fun refreshMods() {
        ctrlBtn?.setTextColor(if (web.ctrl) accent else Color.WHITE)
        altBtn?.setTextColor(if (web.alt) accent else Color.WHITE)
        shiftBtn?.setTextColor(if (web.shift) accent else Color.WHITE)
    }
}
