package com.autoclicker.app.service

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.autoclicker.app.engine.Match
import com.autoclicker.app.engine.Relative
import com.autoclicker.app.engine.orderMatches
import com.autoclicker.app.model.Pick
import com.autoclicker.app.engine.ScenarioRunner
import com.autoclicker.app.model.FindStep
import com.autoclicker.app.model.title
import com.autoclicker.app.storage.LibraryRepository
import com.autoclicker.app.storage.ScenarioRepository
import com.autoclicker.app.vision.TemplateMatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * 시나리오 편집용 화면 지정 흐름.
 * 1) 작은 툴바 표시 → 사용자가 대상 화면으로 이동 → [캡처]
 * 2) 캡처 화면 위에서 영역/점/선 지정 → [확인]
 * 3) 결과를 PickBus 로 보내고 앱으로 복귀
 * 이미지 테스트는 1) 단계에서 [테스트] 로 일치도를 보여준다.
 */
class PickController(
    private val service: ClickerService,
    private val scope: CoroutineScope,
    private val onFinished: () -> Unit,
) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val dp = service.resources.displayMetrics.density
    private var toolbar: View? = null
    private var screen: View? = null
    private var shot: Bitmap? = null
    private val toolbarParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = (60 * dp).toInt() }

    val active get() = toolbar != null || screen != null

    // ───────── 지정 (이미지/위치/스와이프/영역) ─────────

    private var libraryAdded = 0

    fun startPick(req: PickRequest) {
        if (req.purpose is PickPurpose.LibraryAdd) {
            showToolbar(
                (if (libraryAdded > 0) "보관함에 ${libraryAdded}개 저장됨\n" else "보관함에 이미지 모으기\n") +
                    "대상 화면으로 이동한 뒤 [캡처]. 여러 개 연속으로 저장할 수 있어",
                "캡처" to { capture(req) },
                "완료" to { libraryAdded = 0; finish() },
            )
            return
        }
        val what = when (req.purpose) {
            is PickPurpose.LibraryAdd -> "보관함 이미지"
            is PickPurpose.NewTarget, is PickPurpose.ReplaceTarget -> "찾을 이미지"
            is PickPurpose.NewAnchor, is PickPurpose.ReplaceAnchor -> "기준 이미지"
            is PickPurpose.RetrySwipe -> "재시도 스와이프"
            is PickPurpose.Roi -> "검색 영역"
            is PickPurpose.ClickPoint, is PickPurpose.FindClickPoint -> "클릭 위치"
            is PickPurpose.SwipeLine -> "스와이프"
        }
        showToolbar(
            "$what 지정\n대상 화면으로 이동한 뒤 [캡처]를 눌러줘",
            "캡처" to { capture(req) },
            "취소" to { finish() },
        )
    }

    private fun capture(req: PickRequest) {
        removeToolbar()
        scope.launch {
            delay(350) // 툴바가 화면에서 사라진 뒤 캡처
            val bmp = service.captureScreen()
            withContext(Dispatchers.Main) {
                if (bmp == null) {
                    showToolbar("캡처 실패. 다시 시도해줘\n(보안 화면은 캡처가 안 될 수 있어)",
                        "캡처" to { capture(req) }, "취소" to { finish() })
                } else {
                    shot = bmp
                    showPickScreen(req, bmp)
                }
            }
        }
    }

    @SuppressLint("SetTextI18n")
    private fun showPickScreen(req: PickRequest, bmp: Bitmap) {
        val hint = when (req.mode) {
            PickMode.RECT -> if (req.purpose is PickPurpose.Roi) "검색할 영역을 드래그해서 지정" else "찾을 이미지(버튼)를 드래그로 감싸줘\n배경은 적게, 글자/아이콘 위주로"
            PickMode.POINT -> "클릭할 위치를 눌러줘 (드래그로 미세 조정)"
            PickMode.LINE -> "시작점에서 끝점까지 드래그"
        }
        val root = FrameLayout(service)
        val pv = PickView(service, bmp, req.mode)
        root.addView(pv, FrameLayout.LayoutParams(-1, -1))

        val info = label(hint)
        root.addView(info, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = (36 * dp).toInt()
        })

        val ok = button("확인") {}
        ok.isEnabled = false
        val bar = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ok)
            addView(button("다시 캡처") { removeScreen(); startPick(req) })
            addView(button("취소") { finish() })
        }
        root.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = (56 * dp).toInt()
        })

        pv.onChange = {
            ok.isEnabled = pv.hasSelection()
            info.text = hint + describe(pv, req.mode)
        }
        ok.setOnClickListener {
            if (req.purpose is PickPurpose.LibraryAdd) {
                if (saveToLibrary(pv, bmp)) { libraryAdded++; removeScreen(); startPick(req) }
                return@setOnClickListener
            }
            val data = buildResult(req, pv, bmp) ?: return@setOnClickListener
            PickBus.result.value = PickResult(req, data)
            finish()
        }

        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.OPAQUE,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        wm.addView(root, p)
        screen = root
    }

    private fun describe(pv: PickView, mode: PickMode): String = when (mode) {
        PickMode.RECT -> pv.rectBmp()?.let { "\n${it.width().roundToInt()} × ${it.height().roundToInt()} px" } ?: ""
        PickMode.POINT -> pv.point()?.let { "\n(${it[0].roundToInt()}, ${it[1].roundToInt()})" } ?: ""
        PickMode.LINE -> pv.line()?.let { (a, b) ->
            "\n(${a[0].roundToInt()}, ${a[1].roundToInt()}) → (${b[0].roundToInt()}, ${b[1].roundToInt()})"
        } ?: ""
    }

    /** 선택 영역을 잘라 보관함에 바로 저장 */
    private fun saveToLibrary(pv: PickView, bmp: Bitmap): Boolean {
        if (!pv.hasSelection()) return false
        val r = pv.rectBmp() ?: return false
        val l = floor(r.left).toInt().coerceIn(0, bmp.width - 1)
        val t = floor(r.top).toInt().coerceIn(0, bmp.height - 1)
        val rr = ceil(r.right).toInt().coerceIn(l + 1, bmp.width)
        val bb = ceil(r.bottom).toInt().coerceIn(t + 1, bmp.height)
        val lib = LibraryRepository(service)
        val name = lib.newFileName()
        val crop = Bitmap.createBitmap(bmp, l, t, rr - l, bb - t)
        lib.imageFile(name).outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
        crop.recycle()
        val ratio = listOf(l.toFloat() / bmp.width, t.toFloat() / bmp.height, rr.toFloat() / bmp.width, bb.toFloat() / bmp.height)
        lib.register(name, null, ratio)
        return true
    }

    private fun buildResult(req: PickRequest, pv: PickView, bmp: Bitmap): PickData? {
        if (!pv.hasSelection()) return null
        return when (req.mode) {
            PickMode.RECT -> {
                val r = pv.rectBmp()!!
                val l = floor(r.left).toInt().coerceIn(0, bmp.width - 1)
                val t = floor(r.top).toInt().coerceIn(0, bmp.height - 1)
                val rr = ceil(r.right).toInt().coerceIn(l + 1, bmp.width)
                val bb = ceil(r.bottom).toInt().coerceIn(t + 1, bmp.height)
                val file = if (req.purpose is PickPurpose.Roi) null else {
                    val name = "img_${System.currentTimeMillis()}.png"
                    val dir = ScenarioRepository(service).dir(req.scenarioDir).apply { mkdirs() }
                    val crop = Bitmap.createBitmap(bmp, l, t, rr - l, bb - t)
                    File(dir, name).outputStream().use { crop.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    crop.recycle()
                    name
                }
                PickData.Area(l, t, rr, bb, bmp.width, bmp.height, file)
            }
            PickMode.POINT -> pv.point()!!.let { PickData.Point(it[0].roundToInt(), it[1].roundToInt()) }
            PickMode.LINE -> pv.line()!!.let { (a, b) ->
                PickData.Line(a[0].roundToInt(), a[1].roundToInt(), b[0].roundToInt(), b[1].roundToInt())
            }
        }
    }

    // ───────── 이미지 테스트 ─────────

    fun startTest(req: TestRequest) {
        val what = if (req.step is FindStep) "이미지 검색 테스트" else "${req.number}번 단계 실행 테스트"
        showToolbar(
            "$what\n대상 화면으로 이동한 뒤 [테스트]",
            "테스트" to { runTest(req) },
            "닫기" to { finish() },
        )
    }

    private fun runTest(req: TestRequest) {
        removeToolbar()
        scope.launch {
            delay(350)
            val step = LibraryRepository(service).resolveStep(req.step)
            val text = if (step is FindStep) findReport(req.scenarioDir, step, req.fast) else {
                runCatching { ScenarioRunner(service).runSingle(step, req.humanize); "실행 완료: ${step.title()}" }
                    .getOrElse { "실행 실패: ${it.message}" }
            }
            withContext(Dispatchers.Main) {
                showToolbar("테스트 결과\n$text", "다시 테스트" to { runTest(req) }, "닫기" to { finish() })
            }
        }
    }

    private suspend fun findReport(dir: String, step: FindStep, fast: Boolean): String {
        val bmp = service.captureScreen() ?: return "캡처 실패"
        val repo = ScenarioRepository(service)
        val matcher = TemplateMatcher(fast) { repo.imageFile(dir, it) }
        val frame = TemplateMatcher.Frame(bmp)
        bmp.recycle()
        try {
            if (step.targets.isEmpty()) return "이미지가 지정되지 않았어"
            // 실제 실행과 같은 방식으로 한 번 검색해 결과·소요 시간 표시
            val finder = object : com.autoclicker.app.engine.Finder {
                override val width = frame.width
                override val height = frame.height
                override fun find(targets: List<com.autoclicker.app.model.Target>) = matcher.findAll(frame, targets)
            }
            com.autoclicker.app.engine.Search.find(finder, step) // 이미지 파일 로드(첫 반복에만 드는 시간) 제외
            val t0 = System.nanoTime()
            val hit = com.autoclicker.app.engine.Search.find(finder, step)
            val ms = (System.nanoTime() - t0) / 1_000_000
            val head = "실제 검색: ${if (hit != null) "👉 (${hit.cx},${hit.cy})" else "❌ 못 찾음"} · ${ms}ms" +
                (if (fast) "" else " (빠른 검색 꺼짐)") +
                (if (step.anchors.isNotEmpty()) " · ${if (step.targetFirst && step.relation != com.autoclicker.app.model.Relation.CAPTURED) "찾을 이미지 먼저" else "기준 이미지 먼저"}" else "")
            if (step.anchors.isNotEmpty()) return head + "\n" + anchorReport(matcher, frame, step)
            val perTarget = step.targets.mapIndexed { i, t ->
                val m = matcher.best(frame, t, i)
                val ok = m != null && m.score >= t.threshold
                val score = m?.let { "${"%.1f".format(it.score * 100)}%" } ?: "이미지 없음"
                "이미지${i + 1}: ${if (ok) "✅" else "❌"} 최고 유사도 $score (기준 ${"%.0f".format(t.threshold * 100)}%)"
            }
            val hits = orderMatches(matcher.findAll(frame, step.targets), step.pick)
            val order = when (step.pick) {
                Pick.TOPMOST -> "위→아래"; Pick.LEFTMOST -> "왼→오"; Pick.BEST -> "유사도순"; Pick.PRIORITY -> "목록순"
            }
            val scan = if (hits.isEmpty()) "기준 넘는 것 없음 → 실패 처리" else
                "기준 넘는 것 ${hits.size}개 ($order): " + hits.take(6).mapIndexed { k, m ->
                    "${if (k == 0) "👉" else ""}(${m.cx},${m.cy})"
                }.joinToString(" ") + (if (hits.size > 6) " …" else "")
            return (listOf(head) + perTarget + scan).joinToString("\n")
        } finally {
            frame.release(); matcher.release()
        }
    }

    /** 기준 이미지 모드: 기준 이미지별로 그 줄에서 찾을 이미지 유사도 표시 */
    private fun anchorReport(matcher: TemplateMatcher, frame: TemplateMatcher.Frame, step: FindStep): String {
        val hits = orderMatches(matcher.findAll(frame, step.anchors), if (step.pick == Pick.LEFTMOST) Pick.LEFTMOST else Pick.TOPMOST)
        if (hits.isEmpty()) {
            return "기준 이미지를 못 찾음\n" + step.anchors.mapIndexed { i, t ->
                val b = matcher.best(frame, t, i)
                "기준${i + 1}: 최고 유사도 ${b?.let { "%.1f%%".format(it.score * 100) } ?: "이미지 없음"} (기준 ${"%.0f".format(t.threshold * 100)}%)"
            }.joinToString("\n")
        }
        var chosen = false
        return hits.take(8).joinToString("\n") { a ->
            val parts = step.targets.mapIndexed { i, t ->
                val local = t.copy(roi = Relative.roi(a, step.anchors.getOrNull(a.targetIndex), t, step.relation, frame.width, frame.height))
                val b = matcher.best(frame, local, i)
                val ok = b != null && b.score >= t.threshold
                Triple(i, b, ok)
            }
            val ok = parts.any { it.third }
            val mark = if (ok && !chosen) { chosen = true; "👉 클릭 대상" } else if (ok) "✅" else "❌ 건너뜀"
            "기준${a.targetIndex + 1} y=${a.cy}: " + parts.joinToString(", ") { (i, b, _) ->
                "이미지${i + 1} ${b?.let { "%.0f%%".format(it.score * 100) } ?: "-"}"
            } + "  $mark"
        } + if (hits.size > 8) "\n… 외 ${hits.size - 8}개" else ""
    }

    // ───────── 공통 ─────────

    @SuppressLint("ClickableViewAccessibility")
    private fun showToolbar(msg: String, vararg actions: Pair<String, () -> Unit>) {
        removeToolbar()
        val col = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (6 * dp).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 14 * dp; setColor(Color.argb(235, 20, 24, 32))
            }
        }
        val t = TextView(service).apply { text = "$msg\n(이 상자는 끌어서 옮길 수 있어)"; setTextColor(Color.WHITE); textSize = 14f }
        col.addView(t)
        val row = LinearLayout(service).apply { orientation = LinearLayout.HORIZONTAL }
        actions.forEach { (name, fn) -> row.addView(button(name, fn)) }
        col.addView(row)

        var dx = 0f; var dy = 0f; var sx = 0; var sy = 0
        t.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { dx = e.rawX; dy = e.rawY; sx = toolbarParams.x; sy = toolbarParams.y }
                MotionEvent.ACTION_MOVE -> {
                    toolbarParams.x = sx + (e.rawX - dx).toInt(); toolbarParams.y = sy + (e.rawY - dy).toInt()
                    wm.updateViewLayout(col, toolbarParams)
                }
            }
            true
        }
        wm.addView(col, toolbarParams)
        toolbar = col
    }

    private fun label(s: String) = TextView(service).apply {
        text = s; setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
        setPadding((12 * dp).toInt(), (8 * dp).toInt(), (12 * dp).toInt(), (8 * dp).toInt())
        background = GradientDrawable().apply { cornerRadius = 12 * dp; setColor(Color.argb(200, 0, 0, 0)) }
    }

    private fun button(name: String, fn: () -> Unit) = Button(service).apply {
        text = name; isAllCaps = false; setOnClickListener { fn() }
    }

    private fun removeToolbar() { toolbar?.let { runCatching { wm.removeView(it) } }; toolbar = null }
    private fun removeScreen() {
        screen?.let { runCatching { wm.removeView(it) } }; screen = null
        shot?.recycle(); shot = null
    }

    fun finish() {
        libraryAdded = 0
        removeToolbar(); removeScreen()
        onFinished()
    }
}
