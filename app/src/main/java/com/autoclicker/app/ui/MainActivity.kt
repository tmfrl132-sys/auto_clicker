package com.autoclicker.app.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.AdapterView
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.autoclicker.app.service.ClickerService
import com.autoclicker.app.storage.ScenarioRepository
import kotlinx.coroutines.launch

/**
 * 설정 화면 (최소 구성).
 * 사용 흐름: 접근성 켜기 → 시나리오 폴더 가져오기 → 선택 → 대상 앱으로 이동 → 플로팅 ▶ 탭.
 */
class MainActivity : ComponentActivity() {

    private lateinit var repo: ScenarioRepository
    private lateinit var spinner: Spinner
    private lateinit var info: TextView
    private lateinit var status: TextView

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        val msg = runCatching {
            val name = repo.importTree(uri)
            repo.selected = name
            val errs = repo.check(name)
            if (errs.isEmpty()) "가져옴: $name" else "가져옴: $name\n문제:\n- " + errs.joinToString("\n- ")
        }.getOrElse { "가져오기 실패: ${it.message}" }
        refresh(msg)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = ScenarioRepository(this)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        fun button(text: String, onClick: () -> Unit) = Button(this).apply {
            this.text = text; setOnClickListener { onClick() }
            col.addView(this, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }

        status = TextView(this).apply { textSize = 16f }
        col.addView(status)
        button("1. 접근성 서비스 켜기") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        button("2. 시나리오 폴더 가져오기") { pickFolder.launch(null) }
        spinner = Spinner(this)
        col.addView(spinner)
        button("실행") {
            val s = ClickerService.instance
            if (s == null) refresh("접근성 서비스가 꺼져 있음") else { s.start(); moveTaskToBack(true) }
        }
        button("정지") { ClickerService.instance?.stop() }
        info = TextView(this)
        col.addView(info)

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val name = spinner.adapter.getItem(pos) as String
                repo.selected = name
                val errs = repo.check(name)
                info.text = if (errs.isEmpty()) "검증 OK" else "문제:\n- " + errs.joinToString("\n- ")
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        setContentView(ScrollView(this).apply { addView(col) })

        lifecycleScope.launch {
            ClickerService.state.collect { st ->
                status.text = "${if (ClickerService.instance == null) "⚪ 서비스 꺼짐" else if (st.running) "🔴 실행 중" else "🟢 대기"}\n${st.message}"
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh(null)
    }

    private fun refresh(msg: String?) {
        val list = repo.list()
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, list)
        repo.selected?.let { spinner.setSelection(list.indexOf(it).coerceAtLeast(0)) }
        if (msg != null) info.text = msg
        if (list.isEmpty() && msg == null) info.text = "시나리오 없음. 폴더를 가져와 줘."
    }
}
