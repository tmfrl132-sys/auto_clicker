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

    Section("찾을 이미지") {
        if (st.targets.isEmpty()) Text("아래 버튼으로 대상 화면에서 버튼을 잘라 등록해줘", color = MaterialTheme.colorScheme.error)
        st.targets.forEachIndexed { i, t ->
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}. ", style = MaterialTheme.typography.titleSmall)
                    Thumb(File(dir, t.image), Modifier.weight(1f, fill = false))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton({ a.pick(PickMode.RECT, PickPurpose.ReplaceTarget(st.id, i)) }) { Text("다시 캡처") }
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
                SwitchRow("색상까지 비교 (색만 다른 버튼 구분)", t.color) { c -> setTarget(i) { it.copy(color = c) } }
            }
        }
        Button({ a.pick(PickMode.RECT, PickPurpose.NewTarget(st.id)) }, Modifier.fillMaxWidth()) {
            Text(if (st.targets.isEmpty()) "📷 이미지 캡처" else "📷 이미지 추가 (여러 개 중 하나 찾기)")
        }
        if (st.targets.size > 1) {
            Dropdown(
                "여러 개가 보일 때",
                listOf(
                    Pick.PRIORITY to "목록 순서 우선 (1번부터)",
                    Pick.LEFTMOST to "가장 왼쪽", Pick.TOPMOST to "가장 위쪽", Pick.BEST to "가장 비슷한 것",
                ),
                st.pick,
            ) { p -> vm.edit<FindStep>(st.id) { it.copy(pick = p) } }
        }
    }

    Section("인식 성공 시") {
        SwitchRow("클릭하기", st.click) { c -> vm.edit<FindStep>(st.id) { it.copy(click = c) } }
        if (st.click) {
            RadioGroup(listOf(false to "찾은 이미지 위치", true to "지정한 위치"), st.clickAt != null) { fixed ->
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
        NextDropdown("이동", st.onNotFound, steps, index) { n -> vm.edit<FindStep>(st.id) { it.copy(onNotFound = n) } }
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
    if (open) {
        val apps = remember {
            val pm = ctx.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
                .distinctBy { it.second }.sortedBy { it.first }
        }
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton({ open = false }) { Text("닫기") } },
            title = { Text("앱 선택") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(apps) { (label, pkg) ->
                        Text(label, Modifier.fillMaxWidth().clickable {
                            vm.edit<AppStep>(st.id) { it.copy(packageName = pkg, label = label) }; open = false
                        }.padding(vertical = 10.dp))
                    }
                }
            },
        )
    }
}

/** 접힌 상태에서 보여줄 한 줄 요약 */
fun summary(step: Step): String = when (step) {
    is FindStep -> if (step.targets.isEmpty()) "이미지 없음" else
        "이미지 ${step.targets.size}개 · 유사도 ${(step.targets.minOf { it.threshold } * 100).roundToInt()}%" +
            (if (!step.click) " · 클릭 안 함" else "") + (if (step.retries > 0) " · 재시도 ${step.retries}회" else "")
    is ClickStep -> "(${step.x}, ${step.y})" + (if (step.repeat > 1) " × ${step.repeat}" else "")
    is SwipeStep -> "(${step.from[0]}, ${step.from[1]}) → (${step.to[0]}, ${step.to[1]})"
    is DelayStep -> step.maxMs?.let { "%.1f ~ %.1f초".format(step.ms / 1000.0, it / 1000.0) } ?: "%.1f초".format(step.ms / 1000.0)
    is GlobalStep -> ""
    is AppStep -> step.label.ifBlank { "앱 미선택" }
}
