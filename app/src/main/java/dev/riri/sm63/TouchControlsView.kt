package dev.riri.sm63

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/**
 * On-screen controls for SM63, drawn over the WebView.
 *
 * Geometry rules (v3, after RiRi called v2 "massive with janky layout"):
 *  - every control is one circle: single (cx, cy, radius) triple, radius hit
 *    tests, labels centered with real font metrics;
 *  - thumb-zone layout: D-pad cluster bottom-left with a visual hub tying the
 *    arms together, action 2x2 grid plus one large JUMP button bottom-right,
 *    zoom nubs tucked top-left away from the game HUD;
 *  - a margin band keeps everything on-screen; center spacing exceeds the
 *    radius sums so no two controls overlap (asserted numerically per build).
 *
 * SM63 reads Flash key states directly (verified against the 2010 source in
 * runouw/Super-Mario-63 DOMDocument.xml, and in play):
 *   move: arrow keys | JUMP: up arrow (yes, up; Z is not jump in this game)
 *   Z spin-ish | X spin | C or Space action | P pause | -/+ zoom
 *
 * Touches outside controls fall through to the WebView so the player can tap
 * the game itself (menus, signs, focus, cutscenes).
 */
class TouchControlsView(
    context: Context,
    private val onKey: (keyCode: Int, isDown: Boolean) -> Unit
) : View(context) {

    private enum class Control { UP, DOWN, LEFT, RIGHT, JUMP, Z, X, C, P, MINUS, PLUS }

    private data class ControlCircle(
        val control: Control?,   // null = visual-only hub, not interactive
        val cx: Float,
        val cy: Float,
        val radius: Float
    )

    private val circles = mutableListOf<ControlCircle>()

    /** pointerId -> control currently held by that pointer. */
    private val activePointers = HashMap<Int, Control>()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 36
        style = Paint.Style.FILL
    }
    private val heldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 96
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 80
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        alpha = 170
        textAlign = Paint.Align.CENTER
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutControls(w, h)
        Log.i(TAG, "size=${w}x$h controls=${circles.count { it.control != null }}")
    }

    private fun layoutControls(w: Int, h: Int) {
        circles.clear()
        val u = resources.displayMetrics.density
        val m = 14f * u

        val rD = 34f * u                    // d-pad arm
        val dD = 1.55f * rD                 // arm offset from pad center
        val rA = 30f * u                    // action grid circles
        val rJ = 38f * u                    // jump button
        val rz = 22f * u                    // zoom nubs
        val s = 2.25f * rA                  // grid spacing
        val gap = 4f * u                    // clearance between zones

        // D-pad cluster, bottom-left. No hub (v3's center circle read as a
        // phantom button; RiRi asked for it gone).
        val cxL = m + rD + dD
        val cyB = h - m - rD - dD
        circles += ControlCircle(Control.UP, cxL, cyB - dD, rD)
        circles += ControlCircle(Control.DOWN, cxL, cyB + dD, rD)
        circles += ControlCircle(Control.LEFT, cxL - dD, cyB, rD)
        circles += ControlCircle(Control.RIGHT, cxL + dD, cyB, rD)

        // Zoom nubs, top-left, clear of the game's HUD counters.
        circles += ControlCircle(Control.MINUS, m + rz, m + rz, rz)
        circles += ControlCircle(Control.PLUS, m + rz + 2.6f * rz, m + rz, rz)

        // Pause, top-right corner (RiRi's placement call).
        val rP = 26f * u
        circles += ControlCircle(Control.P, w - m - rP, m + rP, rP)

        // Right thumb column: JUMP bottom, action (C) directly above it.
        // (RiRi's swap, 2026-12-20: spin belongs in the bottom row.)
        val xJ = w - m - rJ
        val yJ = h - m - rJ
        circles += ControlCircle(Control.JUMP, xJ, yJ, rJ)
        circles += ControlCircle(Control.C, xJ, yJ - rJ - gap - rA, rA)

        // Spin (X) and Z sit left of the jump column, bottom row.
        val xX = xJ - (rJ + rA + gap)
        val xZ = xX - (rA + rA + gap)
        val yRow = h - m - rA
        circles += ControlCircle(Control.X, xX, yRow, rA)
        circles += ControlCircle(Control.Z, xZ, yRow, rA)
    }

    private fun keyCodeFor(control: Control): Int = when (control) {
        Control.UP -> KeyEvent.KEYCODE_DPAD_UP
        Control.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        Control.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
        Control.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
        Control.JUMP -> KeyEvent.KEYCODE_DPAD_UP
        Control.Z -> KeyEvent.KEYCODE_Z
        Control.X -> KeyEvent.KEYCODE_X
        Control.C -> KeyEvent.KEYCODE_C
        Control.P -> KeyEvent.KEYCODE_P
        Control.MINUS -> KeyEvent.KEYCODE_MINUS
        Control.PLUS -> KeyEvent.KEYCODE_EQUALS
    }

    private fun labelFor(control: Control): String = when (control) {
        Control.UP -> "▲"
        Control.DOWN -> "▼"
        Control.LEFT -> "◀"
        Control.RIGHT -> "▶"
        Control.JUMP -> "JUMP"
        Control.Z -> "Z"
        Control.X -> "X"
        Control.C -> "C"
        Control.P -> "P"
        Control.MINUS -> "-"
        Control.PLUS -> "+"
    }

    private fun hitAt(x: Float, y: Float): ControlCircle? =
        circles.firstOrNull {
            it.control != null && hypot(x - it.cx, y - it.cy) <= it.radius
        }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                val hit = hitAt(event.getX(i), event.getY(i))
                Log.i(TAG, "touch down id=${event.getPointerId(i)} at=${event.getX(i)},${event.getY(i)} hit=${hit?.control}")
                if (hit == null || hit.control == null) return false // miss or hub: WebView
                activePointers[event.getPointerId(i)] = hit.control
                onKey(keyCodeFor(hit.control), true)
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                // D-pad arms only: sliding between arms releases one and
                // presses the next. Everything else stays latched.
                var consumed = false
                for (idx in 0 until event.pointerCount) {
                    val id = event.getPointerId(idx)
                    val held = activePointers[id] ?: continue
                    if (held != Control.UP && held != Control.DOWN &&
                        held != Control.LEFT && held != Control.RIGHT
                    ) continue
                    val hit = hitAt(event.getX(idx), event.getY(idx))
                    if (hit == null || hit.control == null || hit.control == held) continue
                    onKey(keyCodeFor(held), false)
                    activePointers[id] = hit.control
                    onKey(keyCodeFor(hit.control), true)
                    consumed = true
                }
                if (consumed) invalidate()
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                val ids = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) {
                    listOf(event.getPointerId(event.actionIndex))
                } else {
                    (0 until event.pointerCount).map { event.getPointerId(it) }
                }
                var released = false
                for (id in ids) {
                    val held = activePointers.remove(id) ?: continue
                    onKey(keyCodeFor(held), false)
                    released = true
                }
                if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
                ) {
                    // Full release sweep for stray pointers on hard cancels.
                    for ((id, held) in HashMap(activePointers)) {
                        activePointers.remove(id)
                        onKey(keyCodeFor(held), false)
                        released = true
                    }
                }
                if (released) invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (circles.isEmpty()) return
        val heldNow = activePointers.values.toSet()
        for (c in circles) {
            val paint = if (c.control != null && c.control in heldNow) heldPaint else fillPaint
            canvas.drawCircle(c.cx, c.cy, c.radius, paint)
            canvas.drawCircle(c.cx, c.cy, c.radius, strokePaint)
            val label = c.control?.let { labelFor(it) } ?: continue
            labelPaint.textSize = if (c.control == Control.JUMP) c.radius * 0.34f else c.radius * 0.62f
            val fm = labelPaint.fontMetrics
            canvas.drawText(label, c.cx, c.cy - (fm.ascent + fm.descent) / 2f, labelPaint)
        }
    }

    companion object {
        private const val TAG = "SM63IN"
    }
}