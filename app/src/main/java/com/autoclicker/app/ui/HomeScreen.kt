package com.autoclicker.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.autoclicker.app.service.ClickerService
import com.autoclicker.app.storage.ScenarioEntry
import com.autoclicker.app.storage.ScenarioRepository

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    repo: ScenarioRepository,
    refreshKey: Int,
    onEdit: (String) -> Unit,
    onImport: () -> Unit,
    onLibrary: () -> Unit,
) {
    val ctx = LocalContext.current
    val state by ClickerService.state.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    val entries = remember(refreshKey, tick) { repo.entries() }
    val selected = remember(refreshKey, tick) { repo.selected }
    var newDialog by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ScenarioEntry?>(null) }

    Scaffold(topBar = { TopAppBar(title = { Text("오토클리커") }) }) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                val connected = ClickerService.instance != null && state.connected
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (connected) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.errorContainer,
                    ),
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!connected) {
                            Text("접근성 서비스가 꺼져 있어", fontWeight = FontWeight.Bold)
                            Text("설정 > 설치된 앱 > '오토클리커 실행 서비스' 켜기. 켜야 화면 캡처·클릭이 가능해.",
                                style = MaterialTheme.typography.bodySmall)
                            Button({ ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("접근성 설정 열기") }
                        } else {
                            Text(if (state.running) "🔴 실행 중" else "🟢 준비됨", fontWeight = FontWeight.Bold)
                            if (state.message.isNotEmpty()) Text(state.message, style = MaterialTheme.typography.bodySmall)
                            Text("사용법: 시나리오를 고르고(●) 대상 앱으로 가서 화면의 ▶ 버튼을 눌러.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ newDialog = true }, Modifier.weight(1f)) { Text("+ 새 시나리오") }
                    OutlinedButton(onImport, Modifier.weight(1f)) { Text("폴더 가져오기") }
                }
            }
            item {
                OutlinedButton(onLibrary, Modifier.fillMaxWidth()) { Text("🗂 이미지 보관함 · 번들") }
            }
            if (entries.isEmpty()) item { Text("시나리오가 없어. [+ 새 시나리오]로 만들어줘.") }
            items(entries, key = { it.dir }) { e ->
                Card(Modifier.fillMaxWidth().clickable { onEdit(e.dir) }) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(e.dir == selected, { repo.selected = e.dir; tick++ })
                        Column(Modifier.weight(1f)) {
                            Text(e.name, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${e.stepCount}단계 · " + if (e.errors.isEmpty()) "실행 가능" else "고칠 것 ${e.errors.size}개",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (e.errors.isEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            )
                        }
                        TextButton({ repo.duplicate(e.dir); tick++ }) { Text("복제") }
                        TextButton({ deleteTarget = e }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }

    if (newDialog) {
        var name by remember { mutableStateOf("새 시나리오 ${entries.size + 1}") }
        AlertDialog(
            onDismissRequest = { newDialog = false },
            title = { Text("새 시나리오") },
            text = { TextInput("이름", name, { name = it }) },
            confirmButton = {
                TextButton({
                    val d = repo.create(name.ifBlank { "새 시나리오" })
                    repo.selected = d
                    newDialog = false
                    onEdit(d)
                }) { Text("만들기") }
            },
            dismissButton = { TextButton({ newDialog = false }) { Text("취소") } },
        )
    }
    deleteTarget?.let { e ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("삭제할까?") },
            text = { Text("'${e.name}' 과 캡처 이미지가 모두 지워져.") },
            confirmButton = { TextButton({ repo.delete(e.dir); deleteTarget = null; tick++ }) { Text("삭제") } },
            dismissButton = { TextButton({ deleteTarget = null }) { Text("취소") } },
        )
    }
}
