package com.autoclicker.app.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.autoclicker.app.model.FindStep
import com.autoclicker.app.model.Scenario
import com.autoclicker.app.model.ScenarioJson
import com.autoclicker.app.model.images
import com.autoclicker.app.model.LIB_PREFIX
import com.autoclicker.app.model.bundleProblems
import com.autoclicker.app.model.resolveBundles
import java.io.File

data class ScenarioEntry(val dir: String, val name: String, val stepCount: Int, val errors: List<String>)

/**
 * 시나리오 저장소: filesDir/scenarios/<폴더>/scenario.json + 템플릿 이미지들.
 */
class ScenarioRepository(private val ctx: Context) {

    private val root = File(ctx.filesDir, "scenarios").apply { mkdirs() }
    private val prefs = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)

    fun list(): List<String> =
        root.listFiles()?.filter { File(it, FILE).exists() }?.sortedBy { it.lastModified() }?.map { it.name }
            ?: emptyList()

    fun entries(): List<ScenarioEntry> = list().map { d ->
        val s = runCatching { load(d) }.getOrNull()
        ScenarioEntry(d, s?.name ?: d, s?.steps?.size ?: 0, check(d))
    }

    fun dir(name: String) = File(root, name)

    fun load(name: String): Scenario = ScenarioJson.parse(File(dir(name), FILE).readText())

    private val library by lazy { LibraryRepository(ctx) }

    /** 이미지 파일 위치: "lib:xxx" = 보관함, 그 외 = 시나리오 폴더 */
    fun imageFile(dirName: String, image: String): File =
        if (image.startsWith(LIB_PREFIX)) library.imageFile(image.removePrefix(LIB_PREFIX)) else File(dir(dirName), image)

    /** 번들을 펼친 실행용 시나리오 */
    fun loadResolved(name: String): Scenario = load(name).resolveBundles(library.load())

    fun save(dirName: String, s: Scenario) {
        val d = dir(dirName).apply { mkdirs() }
        val tmp = File(d, "$FILE.tmp")
        tmp.writeText(ScenarioJson.encode(s))
        tmp.renameTo(File(d, FILE))
    }

    fun create(name: String): String {
        val d = "sc_${System.currentTimeMillis()}"
        save(d, Scenario(name = name, loop = 1))
        return d
    }

    fun duplicate(dirName: String): String {
        val d = "sc_${System.currentTimeMillis()}"
        dir(dirName).copyRecursively(dir(d))
        val s = load(d)
        save(d, s.copy(name = s.name + " 복사본"))
        return d
    }

    fun delete(dirName: String) {
        dir(dirName).deleteRecursively()
        if (selected == null) prefs.edit().remove("selected").apply()
    }

    var selected: String?
        get() = prefs.getString("selected", null)?.takeIf { dir(it).exists() }
        set(v) = prefs.edit().putString("selected", v).apply()

    /** 실행 가능 여부: JSON 구조 오류 + 이미지 누락 */
    fun check(name: String): List<String> {
        val raw = runCatching { load(name) }.getOrElse { return listOf("파일 읽기 실패: ${it.message}") }
        val lib = library.load()
        val s = raw.resolveBundles(lib)
        val errs = (ScenarioJson.validate(s) + raw.bundleProblems(lib)).toMutableList()
        s.images().filter { !imageFile(name, it).exists() }.forEach { errs += "이미지 파일 없음: $it" }
        return errs
    }


    /** 사용자가 지운/교체한 이미지 파일 삭제 (앱이 만든 img_*.png 만) */
    fun deleteImages(dirName: String, names: Collection<String>) {
        names.filter { it.startsWith("img_") && it.endsWith(".png") }.forEach { File(dir(dirName), it).delete() }
    }

    /** SAF 로 고른 폴더(scenario.json + 이미지)를 통째로 복사. @return 폴더명 */
    fun importTree(tree: Uri): String {
        val src = DocumentFile.fromTreeUri(ctx, tree) ?: error("폴더를 열 수 없음")
        val files = src.listFiles().filter { it.isFile }
        require(files.any { it.name == FILE }) { "$FILE 이 폴더에 없음" }
        val d = "sc_${System.currentTimeMillis()}"
        val dst = dir(d).apply { mkdirs() }
        for (f in files) {
            val n = f.name ?: continue
            if (!(n == FILE || n.lowercase().endsWith(".png") || n.lowercase().endsWith(".jpg"))) continue
            ctx.contentResolver.openInputStream(f.uri)?.use { input ->
                File(dst, n).outputStream().use { input.copyTo(it) }
            }
        }
        return d
    }

    companion object { const val FILE = "scenario.json" }
}
