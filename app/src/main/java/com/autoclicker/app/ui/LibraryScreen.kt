package com.autoclicker.app.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.autoclicker.app.model.Bundle
import com.autoclicker.app.model.LibImage
import kotlin.math.roundToInt

/**
 * 이미지 보관함: 이미지를 미리 모아두고 번들로 묶는다.
 * 시나리오의 이미지 검색 단계에서 번들을 체크하면 안의 이미지가 전부 적용된다.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(vm: EditorViewModel, onBack: () -> Unit, onCapture: () -> Unit) {
    val ctx = LocalContext.current
    val lib by vm.library.collectAsState()
    var openBundle by remember { mutableStateOf<String?>(null) }
    var newBundle by remember { mutableStateOf(false) }
    var deleteImage by remember { mutableStateOf<LibImage?>(null) }
    var deleteBundle by remember { mutableStateOf<Bundle?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("이미지 보관함") },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") } },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onCapture, Modifier.fillMaxWidth()) { Text("📷 연속 캡처로 이미지 모으기") }
                    OutlinedButton({
                        val n = vm.libRepo.importFromScenarios(vm.repo)
                        vm.reloadLibrary()
                        Toast.makeText(ctx, if (n > 0) "${n}개 가져옴 (같은 이미지는 건너뜀)" else "새로 가져올 이미지 없음", Toast.LENGTH_SHORT).show()
                    }, Modifier.fillMaxWidth()) { Text("기존 시나리오 이미지 가져오기") }
                    Text(
                        "① 이미지를 모으고 ② 번들로 묶은 뒤 ③ 시나리오의 이미지 검색 단계에서 번들을 체크해. " +
                            "번들에 이미지를 더 넣으면 그 번들을 쓰는 모든 시나리오에 바로 적용돼.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            // ───── 번들 ─────
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("번들 (${lib.bundles.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton({ newBundle = true }) { Text("+ 새 번들") }
                }
            }
            if (lib.bundles.isEmpty()) item { Text("예: '광고 아이콘', '2원 버튼' 번들을 만들어봐", style = MaterialTheme.typography.bodySmall) }
            items(lib.bundles, key = { it.id }) { b ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clickable { openBundle = if (openBundle == b.id) null else b.id },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(b.name, fontWeight = FontWeight.SemiBold)
                                Text("이미지 ${b.images.size}개 · 유사도 ${(b.threshold * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Text(if (openBundle == b.id) "접기" else "편집", color = MaterialTheme.colorScheme.primary)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            b.images.take(8).forEach { f -> Thumb(vm.libRepo.imageFile(f)) }
                            if (b.images.size > 8) Text("+${b.images.size - 8}")
                        }
                        if (openBundle == b.id) BundleEditor(vm, b, lib.images) { deleteBundle = b }
                    }
                }
            }

            // ───── 이미지 ─────
            item { Text("이미지 (${lib.images.size})", style = MaterialTheme.typography.titleMedium) }
            if (lib.images.isEmpty()) item { Text("아직 없어. 위 버튼으로 모아줘.", style = MaterialTheme.typography.bodySmall) }
            items(lib.images, key = { it.file }) { im ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Thumb(vm.libRepo.imageFile(im.file), Modifier.weight(1f, fill = false))
                            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                TextInput("이름", im.name, { n ->
                                    vm.updateLibrary { l -> l.copy(images = l.images.map { if (it.file == im.file) it.copy(name = n) else it }) }
                                })
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.Center) {
                            lib.bundles.forEach { b ->
                                val inB = im.file in b.images
                                FilterChip(inB, {
                                    vm.updateLibrary { l ->
                                        l.copy(bundles = l.bundles.map {
                                            if (it.id != b.id) it else it.copy(images = if (inB) it.images - im.file else it.images + im.file)
                                        })
                                    }
                                }, { Text(b.name) })
                            }
                            TextButton({ deleteImage = im }) { Text("삭제", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }

    if (newBundle) {
        var name by remember { mutableStateOf("번들 ${lib.bundles.size + 1}") }
        AlertDialog(
            onDismissRequest = { newBundle = false },
            title = { Text("새 번들") },
            text = { TextInput("이름 (예: 광고 아이콘)", name, { name = it }) },
            confirmButton = {
                TextButton({
                    val n = vm.libRepo.newBundle(name.ifBlank { "번들" })
                    vm.reloadLibrary()
                    openBundle = n.bundles.last().id
                    newBundle = false
                }) { Text("만들기") }
            },
            dismissButton = { TextButton({ newBundle = false }) { Text("취소") } },
        )
    }
    deleteImage?.let { im ->
        val used = remember(im.file) { vm.libRepo.usageCount(im.file, vm.repo) }
        val inBundles = lib.bundles.count { im.file in it.images }
        AlertDialog(
            onDismissRequest = { deleteImage = null },
            title = { Text("'${im.name}' 삭제?") },
            text = {
                Text(buildString {
                    append("번들 ${inBundles}개에서 빠져.")
                    if (used > 0) append("\n⚠ 시나리오 ${used}개가 이 이미지를 직접 쓰고 있어. 거기선 '이미지 없음'이 돼.")
                })
            },
            confirmButton = { TextButton({ vm.libRepo.deleteImage(im.file); vm.reloadLibrary(); deleteImage = null }) { Text("삭제") } },
            dismissButton = { TextButton({ deleteImage = null }) { Text("취소") } },
        )
    }
    deleteBundle?.let { b ->
        AlertDialog(
            onDismissRequest = { deleteBundle = null },
            title = { Text("번들 '${b.name}' 삭제?") },
            text = { Text("이미지는 보관함에 남아. 이 번들을 체크한 시나리오는 '고칠 것'으로 표시돼.") },
            confirmButton = {
                TextButton({
                    vm.updateLibrary { l -> l.copy(bundles = l.bundles.filter { it.id != b.id }) }
                    deleteBundle = null; openBundle = null
                }) { Text("삭제") }
            },
            dismissButton = { TextButton({ deleteBundle = null }) { Text("취소") } },
        )
    }
}

@Composable
private fun BundleEditor(vm: EditorViewModel, b: Bundle, images: List<LibImage>, onDelete: () -> Unit) {
    fun upd(f: (Bundle) -> Bundle) = vm.updateLibrary { l -> l.copy(bundles = l.bundles.map { if (it.id == b.id) f(it) else it }) }
    TextInput("번들 이름", b.name, { n -> upd { it.copy(name = n) } })
    Text("유사도 ${(b.threshold * 100).roundToInt()}% (번들 안 이미지 공통)")
    Slider((b.threshold * 100).toFloat(), { v -> upd { it.copy(threshold = v.roundToInt() / 100.0) } }, valueRange = 60f..99f, steps = 38)
    SwitchRow("색상까지 비교", b.color) { c -> upd { it.copy(color = c) } }
    Text("포함할 이미지 체크", style = MaterialTheme.typography.labelMedium)
    if (images.isEmpty()) Text("보관함에 이미지가 없어", style = MaterialTheme.typography.bodySmall)
    images.forEach { im ->
        val inB = im.file in b.images
        Row(
            Modifier.fillMaxWidth().clickable { upd { it.copy(images = if (inB) it.images - im.file else it.images + im.file) } },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(inB, { upd { it.copy(images = if (inB) it.images - im.file else it.images + im.file) } })
            Thumb(vm.libRepo.imageFile(im.file), Modifier.weight(1f, fill = false))
            Text(" ${im.name}", Modifier.weight(1f), maxLines = 1)
        }
    }
    TextButton(onDelete) { Text("번들 삭제", color = MaterialTheme.colorScheme.error) }
}
