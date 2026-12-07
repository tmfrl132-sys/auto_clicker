package com.autoclicker.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.autoclicker.app.model.AppStep
import com.autoclicker.app.model.ClickStep
import com.autoclicker.app.model.DelayStep
import com.autoclicker.app.model.FindStep
import com.autoclicker.app.model.GlobalKind
import com.autoclicker.app.model.GlobalStep
import com.autoclicker.app.model.Scenario
import com.autoclicker.app.model.Step
import com.autoclicker.app.model.SwipeStep
import com.autoclicker.app.model.Target
import com.autoclicker.app.model.images
import com.autoclicker.app.model.unlink
import com.autoclicker.app.model.withId
import com.autoclicker.app.service.PickBus
import com.autoclicker.app.service.PickData
import com.autoclicker.app.service.PickPurpose
import com.autoclicker.app.service.PickResult
import com.autoclicker.app.storage.LibraryRepository
import com.autoclicker.app.storage.ScenarioRepository
import com.autoclicker.app.model.Library
import com.autoclicker.app.model.LIB_PREFIX
import com.autoclicker.app.model.libRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

enum class StepKind(val label: String) {
    FIND("이미지 검색"), CLICK("클릭"), SWIPE("스와이프"), DELAY("지연"),
    BACK("뒤로"), HOME("홈으로"), RECENTS("최근 앱"), APP("앱 실행"),
}

/** 편집 중인 시나리오. 모든 변경은 즉시 저장된다. */
class EditorViewModel(app: Application) : AndroidViewModel(app) {

    val repo = ScenarioRepository(app)
    val libRepo = LibraryRepository(app)

    private val _library = MutableStateFlow(libRepo.load())
    val library: StateFlow<Library> = _library

    fun reloadLibrary() { _library.value = libRepo.load(); refreshErrors() }

    fun updateLibrary(f: (Library) -> Library) { _library.value = libRepo.update(f); refreshErrors() }

    /** 단계 이미지 파일 (보관함 참조 포함) */
    fun imageFile(image: String): java.io.File = repo.imageFile(dir ?: "", image)

    /** 번들 체크/해제 */
    fun toggleBundle(stepId: String, bundleId: String, anchor: Boolean) = edit<FindStep>(stepId) { st ->
        if (anchor) st.copy(anchorBundles = if (bundleId in st.anchorBundles) st.anchorBundles - bundleId else st.anchorBundles + bundleId)
        else st.copy(targetBundles = if (bundleId in st.targetBundles) st.targetBundles - bundleId else st.targetBundles + bundleId)
    }

    /** 보관함 이미지를 단계에 개별 추가 */
    fun addLibraryImages(stepId: String, files: List<String>, anchor: Boolean) = edit<FindStep>(stepId) { st ->
        val lib = _library.value
        val add = files.map { f -> Target(libRef(f), captured = lib.image(f)?.captured) }
        if (anchor) st.copy(anchors = st.anchors + add.filter { a -> st.anchors.none { it.image == a.image } })
        else st.copy(targets = st.targets + add.filter { a -> st.targets.none { it.image == a.image } })
    }

    /** 단계에 직접 캡처한 이미지를 보관함에 복사 */
    fun saveToLibrary(t: Target, name: String): Boolean {
        if (t.image.startsWith(LIB_PREFIX)) return false
        val ok = libRepo.importFile(imageFile(t.image), name, t.captured) != null
        reloadLibrary()
        return ok
    }

    private val _scenario = MutableStateFlow<Scenario?>(null)
    val scenario: StateFlow<Scenario?> = _scenario
    private val _errors = MutableStateFlow<List<String>>(emptyList())
    val errors: StateFlow<List<String>> = _errors
    /** 새로 추가되거나 지정 결과가 들어온 단계 → 펼쳐 보여줌 */
    val focus = MutableStateFlow<String?>(null)

    var dir: String? = null
        private set

    init {
        viewModelScope.launch { PickBus.result.collect { consume() } }
    }

    fun open(d: String) {
        if (dir == d && _scenario.value != null) { consume(); return }
        dir = d
        _scenario.value = runCatching { repo.load(d) }.getOrNull()
        repo.selected = d
        consume() // 대기 중인 캡처 결과부터 반영
        // 대상 앱이 비어 있으면 방금 쓰던 앱으로 채움
        val last = com.autoclicker.app.service.ClickerService.lastApp.value
        if (_scenario.value?.targetPackage == null && last != null)
            update { it.copy(targetPackage = last.first, targetLabel = last.second) }
        refreshErrors()
        consume()
    }

    fun close() { dir = null; _scenario.value = null; focus.value = null }

    fun update(f: (Scenario) -> Scenario) {
        val d = dir ?: return
        val s = _scenario.value ?: return
        val n = f(s)
        _scenario.value = n
        repo.save(d, n)
        // 이번 수정으로 더 이상 안 쓰게 된 이미지만 삭제 (캡처 직후 아직 반영 전인 파일은 건드리지 않음)
        repo.deleteImages(d, s.images() - n.images())
        refreshErrors()
    }

    fun updateStep(id: String, f: (Step) -> Step) =
        update { s -> s.copy(steps = s.steps.map { if (it.id == id) f(it) else it }) }

    inline fun <reified T : Step> edit(id: String, crossinline f: (T) -> Step) =
        updateStep(id) { if (it is T) f(it) else it }

    fun addStep(kind: StepKind): String {
        val s = _scenario.value ?: return ""
        val id = newId(s)
        val step: Step = when (kind) {
            StepKind.FIND -> FindStep(id, pick = com.autoclicker.app.model.Pick.TOPMOST)
            StepKind.CLICK -> ClickStep(id)
            StepKind.SWIPE -> SwipeStep(id)
            StepKind.DELAY -> DelayStep(id)
            StepKind.BACK -> GlobalStep(id, action = GlobalKind.BACK)
            StepKind.HOME -> GlobalStep(id, action = GlobalKind.HOME)
            StepKind.RECENTS -> GlobalStep(id, action = GlobalKind.RECENTS)
            StepKind.APP -> AppStep(id)
        }
        update { it.copy(steps = it.steps + step) }
        focus.value = id
        return id
    }

    /** 이미지 검색 + '기준 이미지' 모드로 바로 시작 */
    fun addAnchorFind(): String {
        val id = addStep(StepKind.FIND)
        edit<FindStep>(id) { it.copy(name = "기준 이미지 옆 찾기", retries = 5, retryDelayMs = 800,
            retrySwipe = listOf(540, 1800, 540, 1000)) }
        return id
    }

    fun deleteStep(id: String) = update { s ->
        s.copy(steps = s.steps.filter { it.id != id }.map { it.unlink(id) })
    }

    fun duplicateStep(id: String) = update { s ->
        val i = s.steps.indexOfFirst { it.id == id }
        if (i < 0) return@update s
        val nid = newId(s)
        focus.value = nid
        s.copy(steps = s.steps.toMutableList().apply { add(i + 1, s.steps[i].withId(nid)) })
    }

    fun moveStep(id: String, delta: Int) = update { s ->
        val i = s.steps.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in s.steps.indices) return@update s
        s.copy(steps = s.steps.toMutableList().apply { add(j, removeAt(i)) })
    }

    private fun newId(s: Scenario): String {
        val max = s.steps.mapNotNull { it.id.removePrefix("s").toIntOrNull() }.maxOrNull() ?: 0
        return "s${max + 1}"
    }

    private fun refreshErrors() {
        _errors.value = dir?.let { repo.check(it) } ?: emptyList()
    }

    /** 서비스에서 돌아온 화면 지정 결과 반영 */
    private fun consume() {
        val r: PickResult = PickBus.result.value ?: return
        val d = dir ?: return
        if (r.request.scenarioDir != d || _scenario.value == null) return
        PickBus.result.value = null
        apply(r)
    }

    private fun apply(r: PickResult) {
        val data = r.data
        when (val p = r.request.purpose) {
            is PickPurpose.NewTarget -> if (data is PickData.Area && data.imageFile != null)
                edit<FindStep>(p.stepId) { it.copy(targets = it.targets + Target(data.imageFile, captured = data.ratio())) }
            is PickPurpose.ReplaceTarget -> if (data is PickData.Area && data.imageFile != null)
                edit<FindStep>(p.stepId) { st ->
                    st.copy(targets = st.targets.mapIndexed { i, t ->
                        if (i != p.index) t else {
                            // '이미지 영역'으로 검색 중이었다면 새 위치로 갱신
                            val wasImageArea = t.captured != null && t.roi == imageArea(t.captured)
                            val cap = data.ratio()
                            t.copy(image = data.imageFile, captured = cap, roi = if (wasImageArea) imageArea(cap) else t.roi)
                        }
                    })
                }
            is PickPurpose.Roi -> if (data is PickData.Area)
                edit<FindStep>(p.stepId) { st ->
                    st.copy(targets = st.targets.mapIndexed { i, t -> if (i == p.index) t.copy(roi = data.ratio()) else t })
                }
            is PickPurpose.NewAnchor -> if (data is PickData.Area && data.imageFile != null)
                edit<FindStep>(p.stepId) { it.copy(anchors = it.anchors + Target(data.imageFile, captured = data.ratio())) }
            is PickPurpose.ReplaceAnchor -> if (data is PickData.Area && data.imageFile != null)
                edit<FindStep>(p.stepId) { st ->
                    st.copy(anchors = st.anchors.mapIndexed { i, t ->
                        if (i == p.index) t.copy(image = data.imageFile, captured = data.ratio()) else t
                    })
                }
            PickPurpose.LibraryAdd -> {}
            is PickPurpose.RetrySwipe -> if (data is PickData.Line)
                edit<FindStep>(p.stepId) { it.copy(retrySwipe = listOf(data.x1, data.y1, data.x2, data.y2)) }
            is PickPurpose.ClickPoint -> if (data is PickData.Point)
                edit<ClickStep>(p.stepId) { it.copy(x = data.x, y = data.y) }
            is PickPurpose.FindClickPoint -> if (data is PickData.Point)
                edit<FindStep>(p.stepId) { it.copy(clickAt = listOf(data.x, data.y)) }
            is PickPurpose.SwipeLine -> if (data is PickData.Line)
                edit<SwipeStep>(p.stepId) { it.copy(from = listOf(data.x1, data.y1), to = listOf(data.x2, data.y2)) }
        }
        focus.value = when (val p = r.request.purpose) {
            is PickPurpose.NewTarget -> p.stepId
            is PickPurpose.ReplaceTarget -> p.stepId
            is PickPurpose.Roi -> p.stepId
            is PickPurpose.ClickPoint -> p.stepId
            is PickPurpose.FindClickPoint -> p.stepId
            is PickPurpose.NewAnchor -> p.stepId
            is PickPurpose.ReplaceAnchor -> p.stepId
            is PickPurpose.RetrySwipe -> p.stepId
            PickPurpose.LibraryAdd -> null
            is PickPurpose.SwipeLine -> p.stepId
        }
    }

    companion object {
        /** 캡처 위치 주변(이미지 크기의 1배씩 여유)만 검색 */
        fun imageArea(c: List<Float>): List<Float> {
            val w = c[2] - c[0]; val h = c[3] - c[1]
            return listOf(
                (c[0] - w).coerceAtLeast(0f), (c[1] - h).coerceAtLeast(0f),
                (c[2] + w).coerceAtMost(1f), (c[3] + h).coerceAtMost(1f),
            )
        }
    }
}
