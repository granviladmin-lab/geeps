package app.geeps

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot
import kotlin.math.min

/** On-screen thumbstick. Reports x (east) and y (north) in -1..1. */
class JoystickView(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var onMove: ((Float, Float) -> Unit)? = null

    private var kx = 0f
    private var ky = 0f
    private val dp = resources.displayMetrics.density
    private val base = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC151A21.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2 * dp; color = 0x882EE6A6.toInt()
    }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2EE6A6.toInt() }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x668A94A3; textAlign = Paint.Align.CENTER; textSize = 11 * dp }

    private val radius get() = min(width, height) / 2f - 4 * dp

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = radius
        c.drawCircle(cx, cy, r, base)
        c.drawCircle(cx, cy, r, ring)
        c.drawText("N", cx, cy - r + 16 * dp, tick)
        c.drawCircle(cx + kx * r * 0.62f, cy + ky * r * 0.62f, r * 0.36f, knob)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val r = radius * 0.62f
                var x = (e.x - width / 2f) / r
                var y = (e.y - height / 2f) / r
                val m = hypot(x, y)
                if (m > 1f) { x /= m; y /= m }
                kx = x; ky = y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { kx = 0f; ky = 0f }
        }
        onMove?.invoke(kx, -ky)
        invalidate()
        return true
    }
}
