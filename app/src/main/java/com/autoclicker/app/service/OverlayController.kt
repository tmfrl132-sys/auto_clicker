package com.autoclicker.app.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

/** 다른 앱 위에 뜨는 ▶/■ 플로팅 버튼. 드래그로 이동, 탭으로 시작/정지. */
class OverlayController(
    private val service: AccessibilityService,
    private val onToggle: () -> Unit,
) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private var view: TextView? = null
    private val dp = service.resources.displayMetrics.density

    private val params = WindowManager.LayoutParams(
        (52 * dp).toInt(), (52 * dp).toInt(),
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
        if (view != null) return
        val v = TextView(service).apply {
            gravity = Gravity.CENTER
            textSize = 20f
            setTextColor(Color.WHITE)
            alpha = 0.8f
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = startX + (e.rawX - downX).toInt()
                    params.y = startY + (e.rawY - downY).toInt()
                    wm.updateViewLayout(v, params); true
                }
                MotionEvent.ACTION_UP -> {
                    if (abs(e.rawX - downX) < 10 * dp && abs(e.rawY - downY) < 10 * dp) onToggle()
                    true
                }
                else -> false
            }
        }
        view = v
        setRunning(false)
        wm.addView(v, params)
    }

    fun setRunning(running: Boolean) {
        val v = view ?: return
        v.text = if (running) "■" else "▶"
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (running) Color.parseColor("#D32F2F") else Color.parseColor("#2E7D32"))
        }
    }

    fun hide() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }
}
