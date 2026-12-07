package com.autoclicker.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 캡처한 화면 위에서 영역(RECT)·점(POINT)·선(LINE)을 지정하는 뷰.
 * 손가락 위치는 돋보기로 확대해 보여준다. 좌표는 모두 캡처 비트맵(=실제 화면) 픽셀 기준.
 */
@SuppressLint("ViewConstructor")
class PickView(ctx: Context, private val bmp: Bitmap, private val mode: PickMode) : View(ctx) {

    private val dp = resources.displayMetrics.density
    private val toView = Matrix()
    private val toBmp = Matrix()
    private var scale = 1f

    /** 비트맵 좌표 */
    private var p1: FloatArray? = null
    private var p2: FloatArray? = null
    private var touching = false

    var onChange: (() -> Unit)? = null

    private val sel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.5f * dp; color = Color.parseColor("#FF1744")
    }
    private val dim = Paint().apply { color = Color.argb(110, 0, 0, 0) }
    private val loupeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3 * dp; color = Color.WHITE
    }
    private val cross = Paint().apply { color = Color.parseColor("#FF1744"); strokeWidth = 1.5f * dp }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        scale = min(w.toFloat() / bmp.width, h.toFloat() / bmp.height)
        toView.setScale(scale, scale)
        toView.postTranslate((w - bmp.width * scale) / 2, (h - bmp.height * scale) / 2)
        toView.invert(toBmp)
    }

    fun hasSelection(): Boolean = when (mode) {
        PickMode.POINT -> p2 != null
        PickMode.RECT -> rectBmp()?.let { it.width() >= 8 && it.height() >= 8 } == true
        PickMode.LINE -> {
            val a = p1; val b = p2
            a != null && b != null && (abs(a[0] - b[0]) + abs(a[1] - b[1])) >= 20
        }
    }

    fun rectBmp(): RectF? {
        val a = p1 ?: return null; val b = p2 ?: return null
        return RectF(min(a[0], b[0]), min(a[1], b[1]), max(a[0], b[0]), max(a[1], b[1]))
    }

    fun point(): FloatArray? = p2
    fun line(): Pair<FloatArray, FloatArray>? { val a = p1 ?: return null; val b = p2 ?: return null; return a to b }

    fun clear() { p1 = null; p2 = null; invalidate(); onChange?.invoke() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val pt = floatArrayOf(e.x, e.y)
        toBmp.mapPoints(pt)
        pt[0] = pt[0].coerceIn(0f, bmp.width - 1f)
        pt[1] = pt[1].coerceIn(0f, bmp.height - 1f)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { touching = true; p1 = pt.copyOf(); p2 = pt.copyOf() }
            MotionEvent.ACTION_MOVE -> { p2 = pt.copyOf() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false; p2 = pt.copyOf(); onChange?.invoke()
            }
        }
        invalidate()
        return true
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        c.drawBitmap(bmp, toView, null)

        when (mode) {
            PickMode.RECT -> rectBmp()?.let { r ->
                val v = RectF(r); toView.mapRect(v)
                // 바깥 어둡게
                c.drawRect(0f, 0f, width.toFloat(), v.top, dim)
                c.drawRect(0f, v.bottom, width.toFloat(), height.toFloat(), dim)
                c.drawRect(0f, v.top, v.left, v.bottom, dim)
                c.drawRect(v.right, v.top, width.toFloat(), v.bottom, dim)
                c.drawRect(v, sel)
            }
            PickMode.POINT -> p2?.let { p ->
                val v = floatArrayOf(p[0], p[1]); toView.mapPoints(v)
                c.drawCircle(v[0], v[1], 14 * dp, sel)
                c.drawLine(v[0] - 22 * dp, v[1], v[0] + 22 * dp, v[1], cross)
                c.drawLine(v[0], v[1] - 22 * dp, v[0], v[1] + 22 * dp, cross)
            }
            PickMode.LINE -> line()?.let { (a, b) ->
                val v = floatArrayOf(a[0], a[1], b[0], b[1]); toView.mapPoints(v)
                c.drawCircle(v[0], v[1], 10 * dp, sel)
                c.drawLine(v[0], v[1], v[2], v[3], sel)
                c.drawCircle(v[2], v[3], 4 * dp, sel)
            }
        }
        if (touching) p2?.let { drawLoupe(c, it) }
    }

    /** 손가락 반대쪽 위 모서리에 3배 확대 돋보기 */
    private fun drawLoupe(c: Canvas, p: FloatArray) {
        val r = 64 * dp
        val v = floatArrayOf(p[0], p[1]); toView.mapPoints(v)
        val cx = if (v[0] < width / 2f) width - r - 16 * dp else r + 16 * dp
        val cy = r + 60 * dp
        val zoom = 3f
        val clip = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
        c.save()
        c.clipPath(clip)
        c.drawColor(Color.BLACK)
        c.translate(cx, cy)
        c.scale(zoom * scale, zoom * scale)
        c.translate(-p[0], -p[1])
        c.drawBitmap(bmp, 0f, 0f, null)
        c.restore()
        c.drawCircle(cx, cy, r, loupeBorder)
        c.drawLine(cx - 10 * dp, cy, cx + 10 * dp, cy, cross)
        c.drawLine(cx, cy - 10 * dp, cx, cy + 10 * dp, cross)
    }
}
