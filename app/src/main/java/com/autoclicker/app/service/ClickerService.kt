package com.autoclicker.app.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.autoclicker.app.engine.Device
import com.autoclicker.app.engine.Match
import com.autoclicker.app.engine.RunResult
import com.autoclicker.app.engine.ScenarioRunner
import com.autoclicker.app.model.GlobalKind
import com.autoclicker.app.model.Target
import com.autoclicker.app.storage.ScenarioRepository
import com.autoclicker.app.ui.MainActivity
import com.autoclicker.app.vision.TemplateMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import kotlin.coroutines.resume

data class RunState(val connected: Boolean = false, val running: Boolean = false, val message: String = "")

/**
 * 접근성 서비스 = 기기 제어 담당.
 * - 화면 캡처: takeScreenshot (Android 11+, 매번 동의 팝업 없음)
 * - 탭/스와이프: dispatchGesture
 * - 뒤로가기 등: performGlobalAction
 * - 편집용 화면 지정/테스트: PickController
 */
class ClickerService : AccessibilityService(), Device {

    companion object {
        private const val TAG = "ClickerService"
        @Volatile var instance: ClickerService? = null
            private set
        private val _state = MutableStateFlow(RunState())
        val state: StateFlow<RunState> = _state
        private val _lastApp = MutableStateFlow<Pair<String, String>?>(null)
        /** (패키지, 이름) */
        val lastApp: StateFlow<Pair<String, String>?> = _lastApp
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var matcher: TemplateMatcher? = null
    private var overlay: OverlayController? = null
    private var picker: PickController? = null
    private var cvReady = false

    override fun onServiceConnected() {
        instance = this
        cvReady = OpenCVLoader.initLocal()
        if (!cvReady) Log.e(TAG, "OpenCV 로드 실패")
        overlay = OverlayController(this, onToggle = { toggle() }).also { it.show() }
        picker = PickController(this, scope) { onPickFinished() }
        _state.value = RunState(true, false, if (cvReady) "준비됨" else "OpenCV 로드 실패")
    }

    /** 마지막으로 앞에 있던 '다른 앱' (우리 앱·시스템 UI·홈 화면 제외) */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg == "com.android.systemui" || pkg == homePackage) return
        if (packageManager.getLaunchIntentForPackage(pkg) == null) return // 키보드 등 실행 불가 패키지 제외
        if (_lastApp.value?.first != pkg) {
            val label = runCatching {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
            _lastApp.value = pkg to label
        }
    }

    private val homePackage: String? by lazy {
        packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            ?.activityInfo?.packageName
    }
    override fun onInterrupt() {}

    override fun onDestroy() {
        stop()
        picker?.finish()
        overlay?.hide()
        scope.cancel()
        instance = null
        _state.value = RunState(false, false, "서비스 꺼짐")
        super.onDestroy()
    }

    val isRunning get() = job?.isActive == true

    fun toggle() = if (isRunning) stop() else start()

    /** 선택된 시나리오 실행 */
    fun start() {
        if (isRunning) return
        if (!cvReady) { report(false, "OpenCV 로드 실패"); return }
        val repo = ScenarioRepository(this)
        val dir = repo.selected ?: run { report(false, "실행할 시나리오를 앱에서 선택해줘"); return }
        val errs = repo.check(dir)
        if (errs.isNotEmpty()) { report(false, "실행 불가: ${errs.first()}"); return }
        val scenario = repo.loadResolved(dir)
        matcher = TemplateMatcher(scenario.fastMatch) { repo.imageFile(dir, it) }

        job = scope.launch {
            report(true, "시작: ${scenario.name}")
            val runner = ScenarioRunner(this@ClickerService, log = { msg -> report(true, msg) })
            val msg = try {
                when (val r = runner.run(scenario)) {
                    is RunResult.Completed -> "완료 (${r.iterations}회)"
                    is RunResult.Stopped -> "정지: ${r.reason}"
                }
            } catch (e: CancellationException) {
                "사용자 정지"
            } catch (e: Exception) {
                Log.e(TAG, "실행 오류", e); "오류: ${e.message}"
            } finally {
                matcher?.release(); matcher = null
            }
            report(false, msg)
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private fun report(running: Boolean, msg: String) {
        Log.i(TAG, msg)
        _state.value = RunState(true, running, msg)
        scope.launch(Dispatchers.Main) { overlay?.setStatus(running, msg) }
    }

    /** 앱에서 시나리오 선택이 바뀌었을 수 있으니 오버레이 글자 갱신 */
    fun refreshOverlay() {
        if (!isRunning) overlay?.setStatus(false, "준비됨")
    }

    // ───────── 편집 지원 ─────────

    fun startPick(req: PickRequest) {
        stop()
        overlay?.hide()
        picker?.startPick(req)
    }

    fun startTest(req: TestRequest) {
        stop()
        overlay?.hide()
        if (!cvReady) { report(false, "OpenCV 로드 실패"); return }
        picker?.startTest(req)
    }

    private fun onPickFinished() {
        overlay?.show()
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }

    // ───────── Device 구현 ─────────

    override suspend fun findAll(targets: List<Target>): List<Match> {
        val m = matcher ?: return emptyList()
        val bmp = captureScreen() ?: return emptyList()
        val frame = TemplateMatcher.Frame(bmp)
        bmp.recycle()
        return try { m.findAll(frame, targets) } finally { frame.release() }
    }

    override suspend fun <R> withFrame(block: (com.autoclicker.app.engine.Finder) -> R): R? {
        val m = matcher ?: return null
        val bmp = captureScreen() ?: return null
        val frame = TemplateMatcher.Frame(bmp)
        bmp.recycle()
        return try {
            block(object : com.autoclicker.app.engine.Finder {
                override val width = frame.width
                override val height = frame.height
                override fun find(targets: List<Target>) = m.findAll(frame, targets)
            })
        } finally { frame.release() }
    }

    override suspend fun tap(x: Int, y: Int, pressMs: Long) {
        val p = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        gesture(GestureDescription.StrokeDescription(p, 0, pressMs))
    }

    override suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long) {
        val p = Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) }
        gesture(GestureDescription.StrokeDescription(p, 0, durationMs))
    }

    override suspend fun global(kind: GlobalKind) {
        val a = when (kind) {
            GlobalKind.BACK -> GLOBAL_ACTION_BACK
            GlobalKind.HOME -> GLOBAL_ACTION_HOME
            GlobalKind.RECENTS -> GLOBAL_ACTION_RECENTS
            GlobalKind.NOTIFICATIONS -> GLOBAL_ACTION_NOTIFICATIONS
        }
        withContext(Dispatchers.Main) { performGlobalAction(a) }
    }

    override suspend fun openApp(packageName: String): Boolean = withContext(Dispatchers.Main) {
        val i = packageManager.getLaunchIntentForPackage(packageName) ?: return@withContext false
        runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    private suspend fun gesture(stroke: GestureDescription.StrokeDescription): Boolean =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val ok = dispatchGesture(
                    GestureDescription.Builder().addStroke(stroke).build(),
                    object : GestureResultCallback() {
                        override fun onCompleted(d: GestureDescription?) { if (cont.isActive) cont.resume(true) }
                        override fun onCancelled(d: GestureDescription?) { if (cont.isActive) cont.resume(false) }
                    }, null,
                )
                if (!ok && cont.isActive) cont.resume(false)
            }
        }

    /** 현재 화면 캡처. 간격 제한(약 1/3초)에 걸리면 잠시 후 재시도. */
    suspend fun captureScreen(): Bitmap? {
        repeat(5) {
            val r = takeOnce()
            if (r.first != null) return r.first
            if (r.second != ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
                Log.w(TAG, "캡처 실패 code=${r.second}")
                return null
            }
            delay(350)
        }
        return null
    }

    private suspend fun takeOnce(): Pair<Bitmap?, Int> = suspendCancellableCoroutine { cont ->
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(res: ScreenshotResult) {
                val hb = res.hardwareBuffer
                val bmp = Bitmap.wrapHardwareBuffer(hb, res.colorSpace)
                    ?.copy(Bitmap.Config.ARGB_8888, false)
                hb.close()
                if (cont.isActive) cont.resume(bmp to 0)
            }
            override fun onFailure(code: Int) { if (cont.isActive) cont.resume(null to code) }
        })
    }
}
