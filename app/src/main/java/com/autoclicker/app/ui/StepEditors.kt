package com.autoclicker.app.ui

import android.content.Context
import android.content.Intent
import android.view.WindowManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.autoclicker.app.model.AppStep
import com.autoclicker.app.model.ClickStep
import com.autoclicker.app.model.ClickType
import com.autoclicker.app.model.DelayStep
import com.autoclicker.app.model.FindStep
import com.autoclicker.app.model.GlobalKind
import com.autoclicker.app.model.GlobalStep
import com.autoclicker.app.model.Pick
import com.autoclicker.app.model.LIB_PREFIX
import com.autoclicker.app.model.Library
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.collectAsState
import com.autoclicker.app.model.Relation
import com.autoclicker.app.model.Step
import com.autoclicker.app.model.SwipeStep
import com.autoclicker.app.model.Target
import com.autoclicker.app.model.withCommon
import com.autoclicker.app.service.PickMode
import com.autoclicker.app.service.PickPurpose
import java.io.File
import kotlin.math.roundToInt

/** 화면 지정/테스트를 서비스에 요청하는 콜백 묶음 */
class EditorActions(
    val pick: (PickMode, PickPurpose) -> Unit,
)

fun screenSize(ctx: Context): Pair<Int, Int> {
    val b = ctx.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
    return b.width() to b.height()
}

@Composable
fun StepEditor(
    vm: EditorViewModel,
    step: Step,
    index: Int,
    steps: List<Step>,
    dir: File,
    actions: EditorActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TextInput("이름 (비우면 기본 이름)", step.name, { n -> vm.updateStep(step.id) { it.withCommon(name = n) } })
        SecondsField("실행 전 대기 (기본 간격에 추가)", step.delayBeforeMs,
            { ms -> vm.updateStep(step.id) { it.withCommon(delayBeforeMs = ms) } }, Modifier.fillMaxWidth())
        when (step) {
            is FindStep -> FindEditor(vm, step, index, steps, dir, actions)
            is ClickStep -> ClickEditor(vm, step, actions)
            is SwipeStep -> SwipeEditor(vm, step, actions)
            is DelayStep -> DelayEditor(vm, step)
            is GlobalStep -> GlobalEditor(vm, step)
            is AppStep -> AppEditor(vm, step)
        }
        if (step !is FindStep) {
            if (step !is DelayStep)
                SecondsField("실행 후 대기", step.delayAfterMs, { ms -> vm.updateStep(step.id) { it.withCommon(delayAfterMs = ms) } },
                    Modifier.fillMaxWidth())
            NextDropdown("이동", step.next, steps, index) { n -> vm.updateStep(step.id) { it.withCommon(next = n) } }
        }
    }
}

// ───────── 이미지 검색 ─────────

private enum class RoiMode { FULL, IMAGE, CUSTOM }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FindEditor(vm: EditorViewModel, st: FindStep, index: Int, steps: List<Step>, dir: File, a: EditorActions) {
    val ctx = LocalContext.current
    val (sw, sh) = remember { screenSize(ctx) }

    fun setTarget(i: Int, f: (Target) -> Target) =
        vm.edit<FindStep>(st.id) { s -> s.copy(targets = s.targets.mapIndexed { k, t -> if (k == i) f(t) else t }) }

    AnchorSection(vm, st, dir, a)

    Section(if (!st.anchorMode()) "찾을 이미지" else "찾을 이미지 (기준 이미지 옆에서 확인할 것)") {
        if (st.targets.isEmpty() && st.targetBundles.isEmpty()) Text("아래 버튼으로 대상 화면에서 버튼을 잘라 등록해줘", color = MaterialTheme.colorScheme.error)
        st.targets.forEachIndexed { i, t ->
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ", style = MaterialTheme.typography.titleSmall)
                    Thumb(vm.imageFile(t.image), Modifier.weight(1f, fill = false))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!t.image.startsWith(LIB_PREFIX))
                        OutlinedButton({ a.pick(PickMode.RECT, PickPurpose.ReplaceTarget(st.id, i)) }) { Text("다시 캡처") }
                    else Text("보관함", style = MaterialTheme.typography.labelSmall)
                    if (!t.image.startsWith(LIB_PREFIX)) SaveToLibraryButton(vm, t)
                    OutlinedButton({
                        vm.edit<FindStep>(st.id) { s -> s.copy(targets = s.targets.filterIndexed { k, _ -> k != i }) }
                    }) { Text("삭제") }
                    if (i > 0) OutlinedButton({
                        vm.edit<FindStep>(st.id) { s ->
                            s.copy(targets = s.targets.toMutableList().apply { add(i - 1, removeAt(i)) })
                        }
                    }) { Text("▲") }
                }
                Text("유사도 ${(t.threshold * 100).roundToInt()}%  (높을수록 엄격)")
                Slider(
                    value = (t.threshold * 100).toFloat(),
                    onValueChange = { v -> setTarget(i) { it.copy(threshold = v.roundToInt() / 100.0) } },
                    valueRange = 60f..99f, steps = 38,
                )
                if (st.anchorMode()) {
                    Text("검색 영역: 기준 이미지 위치로 자동 결정", style = MaterialTheme.typography.bodySmall)
                } else {
                    val mode = when {
                        t.roi == Target.FULL -> RoiMode.FULL
                        t.captured != null && t.roi == EditorViewModel.imageArea(t.captured) -> RoiMode.IMAGE
                        else -> RoiMode.CUSTOM
                    }
                    Text("검색 영역")
                    RadioGroup(
                        buildList {
                            add(RoiMode.FULL to "전체화면")
                            if (t.captured != null) add(RoiMode.IMAGE to "이미지 영역 (캡처한 위치 주변만, 빠름)")
                            add(RoiMode.CUSTOM to "커스텀 지정")
                        }, mode,
                    ) { m ->
                        when (m) {
                            RoiMode.FULL -> setTarget(i) { it.copy(roi = Target.FULL) }
                            RoiMode.IMAGE -> setTarget(i) { it.copy(roi = EditorViewModel.imageArea(it.captured!!)) }
                            RoiMode.CUSTOM -> a.pick(PickMode.RECT, PickPurpose.Roi(st.id, i))
                        }
                    }
                    if (mode == RoiMode.CUSTOM) {
                        val r = t.roi
                        Text(
                            "L ${(r[0] * sw).roundToInt()}  T ${(r[1] * sh).roundToInt()}  " +
                                "W ${((r[2] - r[0]) * sw).roundToInt()}  H ${((r[3] - r[1]) * sh).roundToInt()}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "왼쪽 절반" to listOf(0f, 0f, 0.5f, 1f), "오른쪽 절반" to listOf(0.5f, 0f, 1f, 1f),
                            "위 절반" to listOf(0f, 0f, 1f, 0.5f), "아래 절반" to listOf(0f, 0.5f, 1f, 1f),
                        ).forEach { (l, roi) ->
                            FilterChip(t.roi == roi, { setTarget(i) { it.copy(roi = roi) } }, { Text(l) })
                        }
                        FilterChip(false, { a.pick(PickMode.RECT, PickPurpose.Roi(st.id, i)) }, { Text("화면에서 지정") })
                    }
                }
                SwitchRow("색상까지 비교 (색만 다른 버튼 구분)", t.color) { c -> setTarget(i) { it.copy(color = c) } }
            }
        }
        Button({ a.pick(PickMode.RECT, PickPurpose.NewTarget(st.id)) }, Modifier.fillMaxWidth()) {
            Text(if (st.targets.isEmpty()) "📷 이미지 캡처" else "📷 이미지 추가 (여러 개 중 하나 찾기)")
        }
        LibraryPickers(vm, st, anchor = false)
        Dropdown(
            "여러 개 보일 때 클릭할 것 (스캔 순서)",
            listOf(
                Pick.TOPMOST to "위 → 아래 스캔 (같은 줄은 왼쪽부터)",
                Pick.LEFTMOST to "왼쪽 → 오른쪽 스캔 (같은 열은 위부터)",
                Pick.BEST to "가장 비슷한 것",
                Pick.PRIORITY to "이미지 목록 순서 (1번 이미지 우선)",
            ),
            st.pick,
        ) { p -> vm.edit<FindStep>(st.id) { it.copy(pick = p) } }
        Text("화면을 나눠서 여러 번 찾을 필요 없이, 스캔 순서로 첫 번째 것을 클릭해", style = MaterialTheme.typography.bodySmall)
    }

    Section("인식 성공 시") {
        SwitchRow("클릭하기", st.click) { c -> vm.edit<FindStep>(st.id) { it.copy(click = c) } }
        if (st.click) {
            if (st.anchorMode() && st.clickAt == null) {
                RadioGroup(listOf(false to "찾은 이미지(예: 2원) 클릭", true to "기준 이미지(예: 아이콘) 클릭"), st.clickAnchor) { ca ->
                    vm.edit<FindStep>(st.id) { it.copy(clickAnchor = ca) }
                }
            }
            RadioGroup(listOf(false to "찾은 위치", true to "지정한 고정 위치"), st.clickAt != null) { fixed ->
                if (fixed) a.pick(PickMode.POINT, PickPurpose.FindClickPoint(st.id))
                else vm.edit<FindStep>(st.id) { it.copy(clickAt = null) }
            }
            st.clickAt?.let { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("(${c[0]}, ${c[1]})", Modifier.weight(1f))
                    OutlinedButton({ a.pick(PickMode.POINT, PickPurpose.FindClickPoint(st.id)) }) { Text("위치 다시 지정") }
                }
            }
            IntField("클릭 횟수", st.clickCount, { n -> vm.edit<FindStep>(st.id) { it.copy(clickCount = n.coerceAtLeast(1)) } },
                Modifier.fillMaxWidth(), "회", min = 1)
        }
        SecondsField("실행 후 대기", st.delayAfterMs, { ms -> vm.edit<FindStep>(st.id) { it.copy(delayAfterMs = ms) } },
            Modifier.fillMaxWidth())
        NextDropdown("이동", st.next, steps, index) { n -> vm.edit<FindStep>(st.id) { it.copy(next = n) } }
    }

    Section("인식 실패 시") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IntField("다시 찾기", st.retries, { n -> vm.edit<FindStep>(st.id) { it.copy(retries = n) } },
                Modifier.weight(1f), "회")
            SecondsField("간격", st.retryDelayMs, { ms -> vm.edit<FindStep>(st.id) { it.copy(retryDelayMs = ms) } },
                Modifier.weight(1f))
        }
        Text("0회 = 한 번만 찾고 바로 실패 처리", style = MaterialTheme.typography.bodySmall)
        SwitchRow("다시 찾기 전에 스와이프 (목록 내리며 찾기)", st.retrySwipe != null) { on ->
            vm.edit<FindStep>(st.id) {
                it.copy(retrySwipe = if (on) listOf(540, 1800, 540, 1000) else null,
                    retries = if (on && it.retries == 0) 5 else it.retries)
            }
        }
        st.retrySwipe?.let { sw ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("(${sw[0]}, ${sw[1]}) → (${sw[2]}, ${sw[3]})", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                OutlinedButton({ a.pick(PickMode.LINE, PickPurpose.RetrySwipe(st.id)) }) { Text("화면에서 지정") }
            }
            Text("위로 드래그 = 목록이 아래로 내려감", style = MaterialTheme.typography.bodySmall)
        }
        NextDropdown("이동", st.onNotFound, steps, index) { n -> vm.edit<FindStep>(st.id) { it.copy(onNotFound = n) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnchorSection(vm: EditorViewModel, st: FindStep, dir: File, a: EditorActions) {
    var open by remember { mutableStateOf(st.anchorMode()) }
    Section("기준 이미지 (선택)") {
        if (!open && !st.anchorMode()) {
            Text("예: 쿠팡 아이콘을 먼저 찾고, 그 줄 오른쪽의 '2원'만 확인", style = MaterialTheme.typography.bodySmall)
            OutlinedButton({ open = true }, Modifier.fillMaxWidth()) { Text("기준 이미지 사용하기") }
            return@Section
        }
        Text("기준 이미지를 모두 찾은 뒤 위에서부터 한 줄씩, 그 옆에 아래 '찾을 이미지'가 있는지 확인해. " +
            "없으면(예: 참여완료) 그 줄은 건너뛰어.", style = MaterialTheme.typography.bodySmall)
        st.anchors.forEachIndexed { i, t ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("기준${i + 1}")
                Thumb(vm.imageFile(t.image), Modifier.weight(1f, fill = false))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!t.image.startsWith(LIB_PREFIX)) {
                    OutlinedButton({ a.pick(PickMode.RECT, PickPurpose.ReplaceAnchor(st.id, i)) }) { Text("다시 캡처") }
                    SaveToLibraryButton(vm, t)
                } else Text("보관함", style = MaterialTheme.typography.labelSmall)
                OutlinedButton({ vm.edit<FindStep>(st.id) { s -> s.copy(anchors = s.anchors.filterIndexed { k, _ -> k != i }) } }) {
                    Text("삭제")
                }
            }
            Text("유사도 ${(t.threshold * 100).roundToInt()}%")
            Slider(
                value = (t.threshold * 100).toFloat(),
                onValueChange = { v ->
                    vm.edit<FindStep>(st.id) { s ->
                        s.copy(anchors = s.anchors.mapIndexed { k, x -> if (k == i) x.copy(threshold = v.roundToInt() / 100.0) else x })
                    }
                },
                valueRange = 60f..99f, steps = 38,
            )
        }
        Button({ a.pick(PickMode.RECT, PickPurpose.NewAnchor(st.id)) }, Modifier.fillMaxWidth()) {
            Text(if (st.anchors.isEmpty()) "📷 기준 이미지 캡처 (예: 쿠팡 아이콘)" else "📷 기준 이미지 추가 (예: 하프클럽)")
        }
        LibraryPickers(vm, st, anchor = true)
        if (st.anchorMode()) {
            Dropdown(
                "찾을 이미지 위치",
                listOf(
                    Relation.RIGHT to "같은 줄 오른쪽", Relation.LEFT to "같은 줄 왼쪽", Relation.ROW to "같은 줄 전체",
                    Relation.BELOW to "바로 아래", Relation.CAPTURED to "캡처할 때 위치 관계 그대로",
                ),
                st.relation,
            ) { r -> vm.edit<FindStep>(st.id) { it.copy(relation = r) } }
            if (st.relation != Relation.CAPTURED) {
                SwitchRow("빠른 순서: 찾을 이미지(2원)부터 찾기", st.targetFirst) { v -> vm.edit<FindStep>(st.id) { it.copy(targetFirst = v) } }
                Text(
                    if (st.targetFirst) "2원을 먼저 찾고, 그 줄 왼쪽 좁은 띠에서만 기준 이미지를 확인해. 기준 이미지가 많을수록 빨라지고, 2원이 없으면 기준 이미지는 아예 안 찾아."
                    else "기준 이미지를 화면 전체에서 전부 찾은 뒤 줄마다 확인해. 기준 이미지가 많으면 느려.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

// ───────── 클릭 / 스와이프 / 지연 / 시스템 / 앱 ─────────

@Composable
private fun ClickEditor(vm: EditorViewModel, st: ClickStep, a: EditorActions) {
    Section("클릭 위치") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IntField("X", st.x, { v -> vm.edit<ClickStep>(st.id) { it.copy(x = v) } }, Modifier.weight(1f))
            IntField("Y", st.y, { v -> vm.edit<ClickStep>(st.id) { it.copy(y = v) } }, Modifier.weight(1f))
        }
        Button({ a.pick(PickMode.POINT, PickPurpose.ClickPoint(st.id)) }, Modifier.fillMaxWidth()) { Text("👆 화면에서 위치 지정") }
        IntField("랜덤 반경 (0 = 고정 위치)", st.randomRadiusPx,
            { v -> vm.edit<ClickStep>(st.id) { it.copy(randomRadiusPx = v) } }, Modifier.fillMaxWidth(), "px")
    }
    Section("방식") {
        RadioGroup(listOf(ClickType.TAP to "한번", ClickType.DOUBLE to "두번 (더블 탭)", ClickType.LONG to "길게 (약 0.8초)"), st.type) { t ->
            vm.edit<ClickStep>(st.id) { it.copy(type = t) }
        }
        IntField("반복", st.repeat, { v -> vm.edit<ClickStep>(st.id) { it.copy(repeat = v.coerceAtLeast(1)) } },
            Modifier.fillMaxWidth(), "회", min = 1)
    }
}

@Composable
private fun SwipeEditor(vm: EditorViewModel, st: SwipeStep, a: EditorActions) {
    Section("스와이프") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IntField("X1", st.from[0], { v -> vm.edit<SwipeStep>(st.id) { it.copy(from = listOf(v, it.from[1])) } }, Modifier.weight(1f))
            IntField("Y1", st.from[1], { v -> vm.edit<SwipeStep>(st.id) { it.copy(from = listOf(it.from[0], v)) } }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IntField("X2", st.to[0], { v -> vm.edit<SwipeStep>(st.id) { it.copy(to = listOf(v, it.to[1])) } }, Modifier.weight(1f))
            IntField("Y2", st.to[1], { v -> vm.edit<SwipeStep>(st.id) { it.copy(to = listOf(it.to[0], v)) } }, Modifier.weight(1f))
        }
        Button({ a.pick(PickMode.LINE, PickPurpose.SwipeLine(st.id)) }, Modifier.fillMaxWidth()) { Text("👆 화면에서 드래그로 지정") }
        SecondsField("지속 시간", st.durationMs, { ms -> vm.edit<SwipeStep>(st.id) { it.copy(durationMs = ms.coerceAtLeast(50)) } },
            Modifier.fillMaxWidth())
    }
}

@Composable
private fun DelayEditor(vm: EditorViewModel, st: DelayStep) {
    Section("지연 시간") {
        RadioGroup(listOf(false to "고정 시간", true to "범위 (그 사이 무작위)"), st.maxMs != null) { range ->
            vm.edit<DelayStep>(st.id) { it.copy(maxMs = if (range) it.ms * 2 else null) }
        }
        if (st.maxMs == null) {
            SecondsField("시간", st.ms, { ms -> vm.edit<DelayStep>(st.id) { it.copy(ms = ms) } }, Modifier.fillMaxWidth())
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondsField("최소", st.ms, { ms -> vm.edit<DelayStep>(st.id) { it.copy(ms = ms) } }, Modifier.weight(1f))
                SecondsField("최대", st.maxMs, { ms -> vm.edit<DelayStep>(st.id) { it.copy(maxMs = ms) } }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun GlobalEditor(vm: EditorViewModel, st: GlobalStep) {
    Dropdown(
        "동작",
        listOf(GlobalKind.BACK to "뒤로 (전체 뒤로가기)", GlobalKind.HOME to "홈으로",
            GlobalKind.RECENTS to "최근 앱", GlobalKind.NOTIFICATIONS to "알림창 열기"),
        st.action,
    ) { k -> vm.edit<GlobalStep>(st.id) { it.copy(action = k) } }
}

@Composable
private fun AppEditor(vm: EditorViewModel, st: AppStep) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Section("실행할 앱") {
        Text(if (st.packageName.isBlank()) "선택 안 됨" else "${st.label} (${st.packageName})")
        Button({ open = true }, Modifier.fillMaxWidth()) { Text("앱 고르기") }
    }
    if (open) AppPickerDialog({ open = false }) { label, pkg ->
        vm.edit<AppStep>(st.id) { it.copy(packageName = pkg, label = label) }
    }
}

@Composable
fun AppPickerDialog(onDismiss: () -> Unit, onPick: (label: String, pkg: String) -> Unit) {
    val ctx = LocalContext.current
    val apps = remember {
        val pm = ctx.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .filter { it.second != ctx.packageName }
            .distinctBy { it.second }.sortedBy { it.first }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text("닫기") } },
        title = { Text("앱 선택") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(apps) { (label, pkg) ->
                    Text(label, Modifier.fillMaxWidth().clickable { onPick(label, pkg); onDismiss() }.padding(vertical = 10.dp))
                }
            }
        },
    )
}

fun FindStep.anchorMode() = anchors.isNotEmpty() || anchorBundles.isNotEmpty()

/** 번들 체크 칩 + 보관함 이미지 개별 선택 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryPickers(vm: EditorViewModel, st: FindStep, anchor: Boolean) {
    val lib by vm.library.collectAsState()
    var pickImages by remember { mutableStateOf(false) }
    val checked = if (anchor) st.anchorBundles else st.targetBundles
    if (lib.bundles.isNotEmpty()) {
        Text("번들 체크 (안의 이미지 전부 적용)", style = MaterialTheme.typography.labelMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            lib.bundles.forEach { b ->
                FilterChip(b.id in checked, { vm.toggleBundle(st.id, b.id, anchor) }, { Text("${b.name} (${b.images.size})") })
            }
        }
    }
    if (lib.images.isNotEmpty()) {
        OutlinedButton({ pickImages = true }, Modifier.fillMaxWidth()) { Text("🗂 보관함에서 이미지 고르기") }
    } else if (lib.bundles.isEmpty()) {
        Text("홈 > 이미지 보관함에 미리 캡처해두면 여기서 골라 쓸 수 있어", style = MaterialTheme.typography.bodySmall)
    }
    if (pickImages) LibraryImageDialog(vm, lib, { pickImages = false }) { files -> vm.addLibraryImages(st.id, files, anchor) }
}

@Composable
fun LibraryImageDialog(vm: EditorViewModel, lib: Library, onDismiss: () -> Unit, onDone: (List<String>) -> Unit) {
    var sel by remember { mutableStateOf(setOf<String>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("보관함 이미지 선택") },
        confirmButton = { TextButton({ onDone(sel.toList()); onDismiss() }, enabled = sel.isNotEmpty()) { Text("추가 (${sel.size})") } },
        dismissButton = { TextButton(onDismiss) { Text("취소") } },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(lib.images, key = { it.file }) { im ->
                    Row(
                        Modifier.fillMaxWidth().clickable { sel = if (im.file in sel) sel - im.file else sel + im.file }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(im.file in sel, { sel = if (im.file in sel) sel - im.file else sel + im.file })
                        Thumb(vm.libRepo.imageFile(im.file), Modifier.weight(1f, fill = false))
                        Text(" ${im.name}", Modifier.weight(1f), maxLines = 1)
                    }
                }
            }
        },
    )
}

/** 접힌 상태에서 보여줄 한 줄 요약 */
fun summary(step: Step): String = when (step) {
    is FindStep -> if (step.targets.isEmpty() && step.targetBundles.isEmpty()) "이미지 없음" else
        (if (step.anchorMode()) "기준 ${step.anchors.size + step.anchorBundles.size}개(번들 포함) 옆 · " else "") +
        (if (step.targetBundles.isNotEmpty()) "번들 ${step.targetBundles.size}개 + " else "") +
        (if (step.retrySwipe != null) "스와이프하며 " else "") +
        "이미지 ${step.targets.size}개" + (step.targets.minOfOrNull { it.threshold }?.let { " · 유사도 ${(it * 100).roundToInt()}%" } ?: "") +
            (if (!step.click) " · 클릭 안 함" else "") + (if (step.retries > 0) " · 재시도 ${step.retries}회" else "")
    is ClickStep -> "(${step.x}, ${step.y})" + (if (step.repeat > 1) " × ${step.repeat}" else "")
    is SwipeStep -> "(${step.from[0]}, ${step.from[1]}) → (${step.to[0]}, ${step.to[1]})"
    is DelayStep -> step.maxMs?.let { "%.1f ~ %.1f초".format(step.ms / 1000.0, it / 1000.0) } ?: "%.1f초".format(step.ms / 1000.0)
    is GlobalStep -> ""
    is AppStep -> step.label.ifBlank { "앱 미선택" }
}

/** 직접 캡처한 이미지를 보관함에 복사 (같은 이미지는 한 번만) */
@Composable
private fun SaveToLibraryButton(vm: EditorViewModel, t: Target) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    OutlinedButton({
        val n = vm.library.value.images.size + 1
        val ok = vm.saveToLibrary(t, "이미지 $n")
        android.widget.Toast.makeText(ctx, if (ok) "보관함에 저장" else "이미 보관함에 있어", android.widget.Toast.LENGTH_SHORT).show()
    }) { Text("보관함↓") }
}
