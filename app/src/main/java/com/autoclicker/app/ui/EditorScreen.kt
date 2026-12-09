package com.autoclicker.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.autoclicker.app.model.FindStep
import com.autoclicker.app.model.Next
import com.autoclicker.app.model.Step
import com.autoclicker.app.model.title
import com.autoclicker.app.service.PickMode
import com.autoclicker.app.service.PickPurpose

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(
    vm: EditorViewModel,
    onBack: () -> Unit,
    onPick: (PickMode, PickPurpose) -> Unit,
    onTest: (Int, Step) -> Unit,
) {
    val s = vm.scenario.collectAsState().value ?: run {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("시나리오를 열 수 없음") }
        return
    }
    val errors by vm.errors.collectAsState()
    val focus by vm.focus.collectAsState()
    var expanded by remember { mutableStateOf<String?>(null) }
    var rename by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val dir = vm.repo.dir(vm.dir ?: return)
    val actions = remember { EditorActions(onPick) }

    // 새 단계/지정 결과가 들어온 단계를 펼치고 그 위치로 스크롤
    LaunchedEffect(focus) {
        val f = focus ?: return@LaunchedEffect
        expanded = f
        val i = s.steps.indexOfFirst { it.id == f }
        if (i >= 0) listState.animateScrollToItem(i + 2)
        vm.focus.value = null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") } },
                actions = { IconButton({ rename = true }) { Icon(Icons.Default.Edit, "이름 변경") } },
            )
        },
    ) { pad ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                if (errors.isEmpty()) {
                    Text("✅ 실행 가능 · 대상 앱에서 ▶ 플로팅 버튼을 누르면 실행돼", color = MaterialTheme.colorScheme.primary)
                } else {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                        Column(Modifier.padding(10.dp)) {
                            Text("실행 전에 고쳐야 할 것", fontWeight = FontWeight.Bold)
                            errors.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
            item { ScenarioSettings(vm) }
            itemsIndexed(s.steps, key = { _, st -> st.id }) { i, st ->
                StepCard(
                    vm, st, i, s.steps, expanded == st.id,
                    onToggle = { expanded = if (expanded == st.id) null else st.id },
                    onTest = { onTest(i + 1, st) },
                ) { StepEditor(vm, st, i, s.steps, dir, actions) }
            }
            item {
                Section("액션 추가") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StepKind.entries.forEach { k ->
                            OutlinedButton({
                                val id = vm.addStep(k)
                                // 위치/이미지가 필요한 액션은 추가하자마자 화면 지정으로
                                when (k) {
                                    StepKind.CLICK -> onPick(PickMode.POINT, PickPurpose.ClickPoint(id))
                                    StepKind.SWIPE -> onPick(PickMode.LINE, PickPurpose.SwipeLine(id))
                                    StepKind.FIND -> onPick(PickMode.RECT, PickPurpose.NewTarget(id))
                                    else -> {}
                                }
                            }) { Text("+ ${k.label}") }
                        }
                        OutlinedButton({ vm.addAnchorFind() }) { Text("+ 기준 이미지 옆 찾기") }
                    }
                }
            }
        }
    }

    if (rename) {
        var name by remember { mutableStateOf(s.name) }
        AlertDialog(
            onDismissRequest = { rename = false },
            title = { Text("시나리오 이름") },
            text = { TextInput("이름", name, { name = it }) },
            confirmButton = {
                TextButton({ vm.update { it.copy(name = name.ifBlank { it.name }) }; rename = false }) { Text("저장") }
            },
            dismissButton = { TextButton({ rename = false }) { Text("취소") } },
        )
    }
}

@Composable
private fun ScenarioSettings(vm: EditorViewModel) {
    val s = vm.scenario.collectAsState().value ?: return
    var open by remember { mutableStateOf(false) }
    Section("전체 설정") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IntField("반복 횟수 (0=무한)", s.loop, { v -> vm.update { it.copy(loop = v) } }, Modifier.weight(1f), "회")
            IntField("연속 실패 시 정지", s.maxFailedIterations,
                { v -> vm.update { it.copy(maxFailedIterations = v) } }, Modifier.weight(1f), "회")
        }
        Text("연속 실패: 한 반복 동안 이미지를 하나도 못 찾은 경우. 0 = 정지 안 함", style = MaterialTheme.typography.bodySmall)
        SecondsField("단계 사이 기본 간격", s.stepGapMs, { ms -> vm.update { it.copy(stepGapMs = ms) } }, Modifier.fillMaxWidth())
        Text("모든 단계 실행 전에 이만큼 기다려. 단계별 '실행 전 대기'는 여기에 더해져.", style = MaterialTheme.typography.bodySmall)
        TargetAppRow(vm)
        SwitchRow("빠른 검색 (축소 비교 후 원본 확인)", s.fastMatch) { v -> vm.update { it.copy(fastMatch = v) } }
        Text("화면을 절반으로 줄여 후보를 찾고 후보 자리만 원본으로 다시 확인해. 못 찾는 이미지가 생기면 꺼봐.",
            style = MaterialTheme.typography.bodySmall)
        SwitchRow("사람처럼 (시간·위치 무작위 편차)", s.humanize.enabled) { e ->
            vm.update { it.copy(humanize = it.humanize.copy(enabled = e)) }
        }
        if (s.humanize.enabled) {
            TextButton({ open = !open }) { Text(if (open) "세부 설정 닫기" else "세부 설정") }
            if (open) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IntField("시간 편차", s.humanize.delayJitterPct,
                        { v -> vm.update { it.copy(humanize = it.humanize.copy(delayJitterPct = v.coerceAtMost(50))) } },
                        Modifier.weight(1f), "±%")
                    IntField("이미지 클릭 분산", s.humanize.clickSpreadPct,
                        { v -> vm.update { it.copy(humanize = it.humanize.copy(clickSpreadPct = v.coerceAtMost(90))) } },
                        Modifier.weight(1f), "%")
                }
                IntField("좌표 클릭 편차", s.humanize.fixedJitterPx,
                    { v -> vm.update { it.copy(humanize = it.humanize.copy(fixedJitterPx = v)) } },
                    Modifier.fillMaxWidth(), "±px")
                Text("예: 5초 지연 + 시간 편차 15% → 4.25~5.75초", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun TargetAppRow(vm: EditorViewModel) {
    val s = vm.scenario.collectAsState().value ?: return
    val last by com.autoclicker.app.service.ClickerService.lastApp.collectAsState()
    var picker by remember { mutableStateOf(false) }
    Text("대상 앱: ${s.targetLabel ?: "지정 안 됨"}", fontWeight = FontWeight.SemiBold)
    Text("화면 지정·테스트를 누르면 이 앱이 자동으로 열려", style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton({ picker = true }) { Text("앱 고르기") }
        last?.let { (pkg, label) ->
            if (pkg != s.targetPackage)
                OutlinedButton({ vm.update { it.copy(targetPackage = pkg, targetLabel = label) } }) { Text("방금 쓴 앱: $label") }
        }
    }
    if (picker) AppPickerDialog({ picker = false }) { label, pkg ->
        vm.update { it.copy(targetPackage = pkg, targetLabel = label) }
    }
}

@Composable
private fun StepCard(
    vm: EditorViewModel,
    st: Step,
    i: Int,
    steps: List<Step>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onTest: () -> Unit,
    editor: @Composable () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 10.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(30.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text("${i + 1}", fontWeight = FontWeight.Bold) }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(st.title(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sum = listOfNotNull(
                    summary(st).ifEmpty { null },
                    if (st.delayBeforeMs > 0) "⏱ +${"%.1f".format(st.delayBeforeMs / 1000.0)}초 후 실행" else null,
                ).joinToString(" · ")
                if (sum.isNotEmpty()) Text(sum, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(links(st, i, steps), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }
            IconButton(onTest) { Icon(Icons.Default.PlayArrow, "테스트") }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "메뉴") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("위로") }, { vm.moveStep(st.id, -1); menu = false },
                        leadingIcon = { Icon(Icons.Default.KeyboardArrowUp, null) }, enabled = i > 0)
                    DropdownMenuItem({ Text("아래로") }, { vm.moveStep(st.id, 1); menu = false },
                        leadingIcon = { Icon(Icons.Default.KeyboardArrowDown, null) }, enabled = i < steps.lastIndex)
                    DropdownMenuItem({ Text("복제") }, { vm.duplicateStep(st.id); menu = false })
                    DropdownMenuItem({ Text("삭제", color = MaterialTheme.colorScheme.error) }, { vm.deleteStep(st.id); menu = false })
                }
            }
        }
        if (expanded) Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 12.dp)) { editor() }
    }
}

/** "→ 3번" / "찾음 → 6번 · 실패 → 3번" 형태 */
private fun links(st: Step, i: Int, steps: List<Step>): String {
    fun name(ref: String?): String = when (ref) {
        null -> if (i == steps.lastIndex) "처음(반복)" else "${i + 2}번"
        Next.LOOP -> "처음(반복)"
        Next.STOP -> "종료"
        else -> steps.indexOfFirst { it.id == ref }.let { if (it < 0) "?" else "${it + 1}번" }
    }
    return if (st is FindStep) "찾음 → ${name(st.next)} · 실패 → ${name(st.onNotFound)}" else "→ ${name(st.next)}"
}
