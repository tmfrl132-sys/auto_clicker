package com.autoclicker.app.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * 다른 앱 위에 뜨는 ▶/■ 플로팅 버튼 + 진행 상황 표시.
 * 버튼: 드래그로 이동, 탭으로 시작/정지. 상태 글자는 탭하면 접힘.
 */
class OverlayController(
    private val service: AccessibilityService,
    private val onToggle: () -> Unit,
) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val dp = service.resources.displayMetrics.density
    private var root: LinearLayout? = null
    private var button: TextView? = null
    private var label: TextView? = null
    private var running = false
    private var message = ""

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = 0
        y = (200 * dp).toInt()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        if (root != null) return
        val size = (52 * dp).toInt()
        val b = TextView(service).apply {
            gravity = Gravity.CENTER; textSize = 20f; setTextColor(Color.WHITE); alpha = 0.85f
        }
        val l = TextView(service).apply {
            setTextColor(Color.WHITE); textSize = 12f; maxWidth = (230 * dp).toInt(); maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
            background = GradientDrawable().apply { cornerRadius = 8 * dp; setColor(Color.argb(180, 0, 0, 0)) }
            setOnClickListener { visibility = View.GONE }
        }
        val r = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(b, LinearLayout.LayoutParams(size, size))
            addView(l, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (6 * dp).toInt() })
        }

        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        b.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (e.rawX - downX).toInt()
                    params.y = startY + (e.rawY - downY).toInt()
                    wm.updateViewLayout(r, params); true
                }
                MotionEvent.ACTION_UP -> {
                    if (abs(e.rawX - downX) < 10 * dp && abs(e.rawY - downY) < 10 * dp) onToggle()
                    true
                }
                else -> false
            }
        }
        root = r; button = b; label = l
        render()
        wm.addView(r, params)
    }

    fun setStatus(running: Boolean, msg: String) {
        this.running = running
        this.message = msg
        label?.visibility = View.VISIBLE
        render()
    }

    private fun render() {
        val b = button ?: return
        b.text = if (running) "■" else "▶"
        b.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (running) Color.parseColor("#D32F2F") else Color.parseColor("#2E7D32"))
        }
        label?.text = message
        if (message.isEmpty()) label?.visibility = View.GONE
    }

    fun hide() {
        root?.let { runCatching { wm.removeView(it) } }
        root = null; button = null; label = null
    }
}
