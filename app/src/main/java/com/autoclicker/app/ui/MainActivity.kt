package com.autoclicker.app.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.autoclicker.app.model.Step
import com.autoclicker.app.service.ClickerService
import com.autoclicker.app.service.PickMode
import com.autoclicker.app.service.PickPurpose
import com.autoclicker.app.service.PickRequest
import com.autoclicker.app.service.TestRequest

/**
 * 화면 구성: 홈(시나리오 목록) ↔ 편집기.
 * 화면 지정/테스트는 접근성 서비스가 대상 앱 위에서 처리하고, 끝나면 이 앱으로 돌아온다.
 */
class MainActivity : ComponentActivity() {

    private val vm: EditorViewModel by viewModels()
    private var refreshKey by mutableIntStateOf(0)

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching { vm.repo.importTree(uri) }
            .onSuccess { vm.repo.selected = it; toast("가져옴") }
            .onFailure { toast("가져오기 실패: ${it.message}") }
        refreshKey++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val scheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = scheme) {
                var editing by rememberSaveable { mutableStateOf<String?>(null) }
                editing?.let { vm.open(it) }
                if (editing == null) {
                    HomeScreen(vm.repo, refreshKey, onEdit = { editing = it }, onImport = { pickFolder.launch(null) })
                } else {
                    BackHandler { vm.close(); editing = null; refreshKey++ }
                    EditorScreen(
                        vm,
                        onBack = { vm.close(); editing = null; refreshKey++ },
                        onPick = ::pick,
                        onTest = ::test,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshKey++
    }

    private fun service(): ClickerService? = ClickerService.instance.also {
        if (it == null) toast("접근성 서비스를 먼저 켜줘 (홈 화면 위쪽 버튼)")
    }

    private fun pick(mode: PickMode, purpose: PickPurpose) {
        val d = vm.dir ?: return
        val s = service() ?: return
        s.startPick(PickRequest(d, mode, purpose))
        moveTaskToBack(true)
    }

    private fun test(number: Int, step: Step) {
        val d = vm.dir ?: return
        val sc = vm.scenario.value ?: return
        val s = service() ?: return
        s.startTest(TestRequest(d, number, step, sc.humanize))
        moveTaskToBack(true)
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
}
