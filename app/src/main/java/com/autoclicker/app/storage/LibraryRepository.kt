package com.autoclicker.app.storage

import android.content.Context
import com.autoclicker.app.model.Bundle
import com.autoclicker.app.model.LIB_PREFIX
import com.autoclicker.app.model.LibImage
import com.autoclicker.app.model.Library
import com.autoclicker.app.model.ScenarioJson
import com.autoclicker.app.model.Step
import com.autoclicker.app.model.FindStep
import com.autoclicker.app.model.images
import com.autoclicker.app.model.resolveBundles
import java.io.File
import java.security.MessageDigest

/** 이미지 보관함 저장소: filesDir/library/library.json + images/ 폴더 */
class LibraryRepository(ctx: Context) {

    private val root = File(ctx.filesDir, "library").apply { mkdirs() }
    val imageDir = File(root, "images").apply { mkdirs() }
    private val file = File(root, "library.json")

    fun load(): Library = runCatching {
        ScenarioJson.json.decodeFromString(Library.serializer(), file.readText())
    }.getOrDefault(Library())

    @Synchronized
    fun save(lib: Library) {
        val tmp = File(root, "library.json.tmp")
        tmp.writeText(ScenarioJson.json.encodeToString(Library.serializer(), lib))
        tmp.renameTo(file)
    }

    @Synchronized
    fun update(f: (Library) -> Library): Library {
        val n = f(load()); save(n); return n
    }

    fun imageFile(file: String) = File(imageDir, file)

    fun newFileName() = "lib_${System.currentTimeMillis()}.png"

    /** 이미 imageDir 에 쓴 파일을 보관함에 등록 */
    fun register(file: String, name: String?, captured: List<Float>?): Library = update { lib ->
        val n = name ?: "이미지 ${lib.images.size + 1}"
        lib.copy(images = lib.images + LibImage(file, n, captured, System.currentTimeMillis()))
    }

    /** 다른 곳의 이미지 파일을 복사해 등록. 내용이 같은 이미지가 이미 있으면 그걸 반환 */
    fun importFile(src: File, name: String, captured: List<Float>?): String? {
        if (!src.exists()) return null
        val h = hash(src)
        load().images.firstOrNull { imageFile(it.file).let { f -> f.exists() && hash(f) == h } }?.let { return it.file }
        val f = newFileName().let { base -> if (imageFile(base).exists()) "${base.removeSuffix(".png")}_${h.take(6)}.png" else base }
        src.copyTo(imageFile(f), overwrite = true)
        register(f, name, captured)
        return f
    }

    fun deleteImage(file: String) = update { lib ->
        imageFile(file).delete()
        lib.copy(
            images = lib.images.filter { it.file != file },
            bundles = lib.bundles.map { b -> b.copy(images = b.images - file) },
        )
    }

    fun newBundle(name: String): Library = update {
        it.copy(bundles = it.bundles + Bundle("b_${System.currentTimeMillis()}", name))
    }

    /** 모든 시나리오에서 쓰는 이미지를 보관함으로 복사 (중복 내용은 건너뜀). @return 새로 추가된 수 */
    fun importFromScenarios(scenarios: ScenarioRepository): Int {
        val before = load().images.size
        for (d in scenarios.list()) {
            val s = runCatching { scenarios.load(d) }.getOrNull() ?: continue
            val all = s.steps.filterIsInstance<FindStep>().flatMap { st ->
                st.targets.map { it to "찾을" } + st.anchors.map { it to "기준" }
            }
            all.forEachIndexed { i, (t, kind) ->
                if (t.image.startsWith(LIB_PREFIX)) return@forEachIndexed
                importFile(File(scenarios.dir(d), t.image), "${s.name} · $kind ${i + 1}", t.captured)
            }
        }
        return load().images.size - before
    }

    /** 보관함 이미지를 직접 참조하는 시나리오 수 (삭제 경고용) */
    fun usageCount(file: String, scenarios: ScenarioRepository): Int =
        scenarios.list().count { d ->
            runCatching { scenarios.load(d) }.getOrNull()?.images()?.contains(LIB_PREFIX + file) == true
        }

    fun resolveStep(step: Step): Step = if (step is FindStep) step.resolveBundles(load()) else step

    private fun hash(f: File): String =
        MessageDigest.getInstance("MD5").digest(f.readBytes()).joinToString("") { "%02x".format(it) }
}
