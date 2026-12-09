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
                var library by rememberSaveable { mutableStateOf(false) }
                if (library && editing == null) {
                    BackHandler { library = false; refreshKey++ }
                    LibraryScreen(vm, onBack = { library = false; refreshKey++ }, onCapture = ::captureToLibrary)
                } else if (editing == null) {
                    HomeScreen(vm.repo, refreshKey, onEdit = { editing = it }, onImport = { pickFolder.launch(null) },
                        onLibrary = { vm.reloadLibrary(); library = true })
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

    override fun onPause() {
        super.onPause()
        ClickerService.instance?.refreshOverlay()
    }

    override fun onResume() {
        super.onResume()
        refreshKey++
        vm.reloadLibrary()
    }

    private fun service(): ClickerService? = ClickerService.instance.also {
        if (it == null) toast("접근성 서비스를 먼저 켜줘 (홈 화면 위쪽 버튼)")
    }

    private fun pick(mode: PickMode, purpose: PickPurpose) {
        val d = vm.dir ?: return
        val s = service() ?: return
        s.startPick(PickRequest(d, mode, purpose))
        goToTarget()
    }

    private fun test(number: Int, step: Step) {
        val d = vm.dir ?: return
        val sc = vm.scenario.value ?: return
        val s = service() ?: return
        s.startTest(TestRequest(d, number, step, sc.humanize, sc.fastMatch))
        goToTarget()
    }

    /** 보관함용 연속 캡처: 대상 앱 위에서 [캡처]를 계속 누르면 쌓인다 */
    private fun captureToLibrary() {
        val s = service() ?: return
        s.startPick(PickRequest("", PickMode.RECT, PickPurpose.LibraryAdd))
        goToTarget()
    }

    /** 대상 앱을 앞으로 불러옴. 모르면 이 앱만 뒤로 보냄 */
    private fun goToTarget() {
        val pkg = vm.scenario.value?.targetPackage ?: ClickerService.lastApp.value?.first
        val i = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
        if (i != null) {
            startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            moveTaskToBack(true)
            toast("대상 앱을 직접 열어줘 (전체 설정에서 대상 앱을 지정하면 자동으로 열려)")
        }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
}
