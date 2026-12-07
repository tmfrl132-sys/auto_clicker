package com.autoclicker.app.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.view.WindowManager
import com.autoclicker.app.storage.ScenarioRepository
import kotlin.math.abs

/**
 * 다른 앱 위에 뜨는 작은 컨트롤.
 * [▶/■] 탭 = 시작/정지, 드래그 = 이동
 * [☰]   탭 = 실행할 시나리오 선택
 * 옆 글자 = 진행 상황 (탭하면 숨김)
 */
class OverlayController(
    private val service: AccessibilityService,
    private val onToggle: () -> Unit,
) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val dp = service.resources.displayMetrics.density
    private val repo = ScenarioRepository(service)
    private var root: LinearLayout? = null
    private var button: TextView? = null
    private var menu: TextView? = null
    private var label: TextView? = null
    private var picker: View? = null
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
        val size = (26 * dp).toInt() // 기존 52dp의 절반
        val b = TextView(service).apply {
            gravity = Gravity.CENTER; textSize = 11f; setTextColor(Color.WHITE); alpha = 0.85f
        }
        val m = TextView(service).apply {
            gravity = Gravity.CENTER; textSize = 11f; setTextColor(Color.WHITE); alpha = 0.85f; text = "☰"
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#455A64")) }
            setOnClickListener { togglePicker() }
        }
        val l = TextView(service).apply {
            setTextColor(Color.WHITE); textSize = 11f; maxWidth = (220 * dp).toInt(); maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding((6 * dp).toInt(), (3 * dp).toInt(), (6 * dp).toInt(), (3 * dp).toInt())
            background = GradientDrawable().apply { cornerRadius = 6 * dp; setColor(Color.argb(180, 0, 0, 0)) }
            setOnClickListener { visibility = View.GONE }
        }
        val r = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(b, LinearLayout.LayoutParams(size, size))
            addView(m, LinearLayout.LayoutParams(size, size).apply { leftMargin = (4 * dp).toInt() })
            addView(l, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (4 * dp).toInt() })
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
                    if (abs(e.rawX - downX) < 8 * dp && abs(e.rawY - downY) < 8 * dp) { closePicker(); onToggle() }
                    true
                }
                else -> false
            }
        }
        root = r; button = b; menu = m; label = l
        if (message.isEmpty()) message = selectedText()
        render()
        wm.addView(r, params)
    }

    fun setStatus(running: Boolean, msg: String) {
        this.running = running
        this.message = if (!running && msg == "준비됨") selectedText() else msg
        label?.visibility = View.VISIBLE
        if (running) closePicker()
        render()
    }

    private fun selectedText(): String {
        val d = repo.selected ?: return "☰ 눌러서 시나리오 선택"
        val name = runCatching { repo.load(d).name }.getOrDefault(d)
        return "선택: $name"
    }

    private fun render() {
        val b = button ?: return
        b.text = if (running) "■" else "▶"
        b.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (running) Color.parseColor("#D32F2F") else Color.parseColor("#2E7D32"))
        }
        menu?.visibility = if (running) View.GONE else View.VISIBLE
        label?.text = message
        if (message.isEmpty()) label?.visibility = View.GONE
    }

    // ───────── 시나리오 선택 목록 ─────────

    private fun togglePicker() = if (picker != null) closePicker() else openPicker()

    private fun openPicker() {
        if (running) return
        val entries = repo.entries()
        val selected = repo.selected
        val pad = (12 * dp).toInt()
        val col = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        col.addView(TextView(service).apply {
            text = "실행할 시나리오"; setTextColor(Color.WHITE); textSize = 15f; setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, (6 * dp).toInt())
        })
        if (entries.isEmpty()) {
            col.addView(item("시나리오가 없어. 앱에서 먼저 만들어줘.", Color.LTGRAY) {})
        }
        entries.forEach { e ->
            val ok = e.errors.isEmpty()
            val mark = if (e.dir == selected) "● " else "○ "
            val sub = if (ok) "${e.stepCount}단계" else "고칠 것 ${e.errors.size}개"
            col.addView(item("$mark${e.name}  ·  $sub", if (ok) Color.WHITE else Color.parseColor("#FF8A80")) {
                repo.selected = e.dir
                closePicker()
                message = "선택: ${e.name}" + if (ok) "" else " (실행 불가: ${e.errors.first()})"
                label?.visibility = View.VISIBLE
                render()
            })
        }
        col.addView(item("닫기", Color.parseColor("#90CAF9")) { closePicker() })

        val box = ScrollView(service).apply {
            addView(col)
            background = GradientDrawable().apply { cornerRadius = 14 * dp; setColor(Color.argb(240, 20, 24, 32)) }
        }
        val p = WindowManager.LayoutParams(
            (300 * dp).toInt(), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.CENTER }
        // 목록이 길면 화면 60%까지만
        val maxH = (service.resources.displayMetrics.heightPixels * 0.6).toInt()
        box.measure(View.MeasureSpec.makeMeasureSpec(p.width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        if (box.measuredHeight > maxH) p.height = maxH
        wm.addView(box, p)
        picker = box
    }

    private fun item(text: String, color: Int, onClick: () -> Unit) = TextView(service).apply {
        this.text = text; setTextColor(color); textSize = 15f
        maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
        setOnClickListener { onClick() }
    }

    private fun closePicker() {
        picker?.let { runCatching { wm.removeView(it) } }
        picker = null
    }

    fun hide() {
        closePicker()
        root?.let { runCatching { wm.removeView(it) } }
        root = null; button = null; menu = null; label = null
    }
}
