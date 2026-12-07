package com.autoclicker.app.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.autoclicker.app.model.Next
import com.autoclicker.app.model.Step
import com.autoclicker.app.model.title
import java.io.File
import kotlin.math.roundToLong

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

/** 숫자 입력. 입력 중 "0." 같은 중간 상태를 유지하도록 로컬 텍스트를 따로 둔다. */
@Composable
fun NumberField(
    label: String,
    value: Double,
    onValue: (Double) -> Unit,
    modifier: Modifier = Modifier,
    suffix: String = "",
    decimal: Boolean = false,
    min: Double = 0.0,
) {
    fun fmt(v: Double) = if (decimal) (if (v % 1.0 == 0.0) v.toLong().toString() else "%.2f".format(v).trimEnd('0'))
    else v.toLong().toString()
    var text by remember { mutableStateOf(fmt(value)) }
    LaunchedEffect(value) { if (text.toDoubleOrNull() != value) text = fmt(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t
            t.toDoubleOrNull()?.takeIf { it >= min }?.let { onValue(if (decimal) it else it.toLong().toDouble()) }
        },
        label = { Text(label) },
        suffix = { if (suffix.isNotEmpty()) Text(suffix) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
fun IntField(label: String, value: Int, onValue: (Int) -> Unit, modifier: Modifier = Modifier, suffix: String = "", min: Int = 0) =
    NumberField(label, value.toDouble(), { onValue(it.toInt()) }, modifier, suffix, false, min.toDouble())

/** 밀리초 값을 '초' 단위(소수)로 편집 */
@Composable
fun SecondsField(label: String, ms: Long, onMs: (Long) -> Unit, modifier: Modifier = Modifier) =
    NumberField(label, ms / 1000.0, { onMs((it * 1000).roundToLong()) }, modifier, "초", decimal = true)

@Composable
fun TextInput(label: String, value: String, onValue: (String) -> Unit, modifier: Modifier = Modifier.fillMaxWidth()) {
    var text by remember { mutableStateOf(value) }
    LaunchedEffect(value) { if (text != value) text = value }
    OutlinedTextField(text, { text = it; onValue(it) }, label = { Text(label) }, singleLine = true, modifier = modifier)
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
fun <T> RadioGroup(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column {
        options.forEach { (v, l) ->
            Row(
                Modifier.fillMaxWidth().selectable(v == selected) { onSelect(v) }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(v == selected, { onSelect(v) })
                Text(l)
            }
        }
    }
}

@Composable
fun <T> Dropdown(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box {
            OutlinedButton({ open = true }, Modifier.fillMaxWidth()) {
                Text(options.firstOrNull { it.first == selected }?.second ?: "-", Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.ArrowDropDown, null)
            }
            DropdownMenu(open, { open = false }) {
                options.forEach { (v, l) ->
                    DropdownMenuItem(text = { Text(l) }, onClick = { onSelect(v); open = false })
                }
            }
        }
    }
}

/** 다음 단계 선택. null = 목록상 다음 */
@Composable
fun NextDropdown(label: String, value: String?, steps: List<Step>, selfIndex: Int, onChange: (String?) -> Unit) {
    val isLast = selfIndex == steps.lastIndex
    val opts = buildList<Pair<String?, String>> {
        add(null to if (isLast) "다음 (마지막 → 처음부터 반복)" else "다음 단계 (${selfIndex + 2}번)")
        steps.forEachIndexed { i, s -> if (i != selfIndex) add(s.id to "${i + 1}번. ${s.title()}") }
        steps.getOrNull(selfIndex)?.let { add(it.id to "${selfIndex + 1}번. 이 단계 다시") }
        add(Next.LOOP to "처음으로 (다음 반복)")
        add(Next.STOP to "시나리오 종료")
    }
    Dropdown(label, opts, value, onChange)
}

@Composable
fun Thumb(file: File, modifier: Modifier = Modifier) {
    val bmp = remember(file.path, file.lastModified()) {
        runCatching { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }.getOrNull()
    }
    if (bmp != null) {
        Image(
            bmp, null,
            modifier.heightIn(max = 64.dp).widthIn(max = 180.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp)),
            contentScale = ContentScale.Fit,
        )
    } else {
        Text("이미지 없음", color = MaterialTheme.colorScheme.error, modifier = modifier)
    }
}
