package com.autoclicker.app.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.autoclicker.app.model.FindStep
import com.autoclicker.app.model.Scenario
import com.autoclicker.app.model.ScenarioJson
import java.io.File

/**
 * 시나리오 저장소: filesDir/scenarios/<폴더명>/scenario.json + 템플릿 이미지들.
 */
class ScenarioRepository(private val ctx: Context) {

    private val root = File(ctx.filesDir, "scenarios").apply { mkdirs() }
    private val prefs = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)

    fun list(): List<String> =
        root.listFiles()?.filter { File(it, FILE).exists() }?.map { it.name }?.sorted() ?: emptyList()

    fun dir(name: String) = File(root, name)

    fun load(name: String): Scenario = ScenarioJson.parse(File(dir(name), FILE).readText())

    var selected: String?
        get() = prefs.getString("selected", null)?.takeIf { it in list() }
        set(v) = prefs.edit().putString("selected", v).apply()

    /** 검증 결과: JSON 구조 오류 + 이미지 누락 */
    fun check(name: String): List<String> {
        val s = runCatching { load(name) }.getOrElse { return listOf("JSON 파싱 실패: ${it.message}") }
        val errs = ScenarioJson.validate(s).toMutableList()
        val d = dir(name)
        s.steps.filterIsInstance<FindStep>().flatMap { it.targets }.map { it.image }.distinct()
            .filter { !File(d, it).exists() }.forEach { errs += "이미지 없음: $it" }
        return errs
    }

    /** SAF 로 고른 폴더(scenario.json + 이미지)를 통째로 복사. @return 폴더명 */
    fun importTree(tree: Uri): String {
        val src = DocumentFile.fromTreeUri(ctx, tree) ?: error("폴더를 열 수 없음")
        val name = (src.name ?: "scenario").replace(Regex("[^\\w가-힣.-]"), "_")
        val files = src.listFiles().filter { it.isFile }
        require(files.any { it.name == FILE }) { "$FILE 이 폴더에 없음" }
        val dst = dir(name).apply { deleteRecursively(); mkdirs() }
        for (f in files) {
            val n = f.name ?: continue
            if (!(n == FILE || n.lowercase().endsWith(".png") || n.lowercase().endsWith(".jpg"))) continue
            ctx.contentResolver.openInputStream(f.uri)?.use { input ->
                File(dst, n).outputStream().use { input.copyTo(it) }
            }
        }
        return name
    }

    companion object { const val FILE = "scenario.json" }
}
