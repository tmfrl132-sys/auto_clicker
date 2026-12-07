package com.autoclicker.app.model

import kotlinx.serialization.Serializable

/**
 * 이미지 보관함: 모든 시나리오가 함께 쓰는 캡처 이미지 + 번들(묶음).
 * 시나리오에서 보관함 이미지는 "lib:<파일명>" 으로 참조한다.
 */
@Serializable
data class Library(
    val images: List<LibImage> = emptyList(),
    val bundles: List<Bundle> = emptyList(),
) {
    fun image(file: String) = images.firstOrNull { it.file == file }
    fun bundle(id: String) = bundles.firstOrNull { it.id == id }
}

@Serializable
data class LibImage(
    val file: String,
    val name: String,
    /** 캡처한 화면 위치 (비율). '이미지 영역' 검색·위치 관계에 사용 */
    val captured: List<Float>? = null,
    val createdAt: Long = 0,
)

@Serializable
data class Bundle(
    val id: String,
    val name: String,
    /** LibImage.file 목록 */
    val images: List<String> = emptyList(),
    /** 이 번들 이미지들의 유사도 기준 */
    val threshold: Double = 0.9,
    val color: Boolean = true,
)

const val LIB_PREFIX = "lib:"

fun libRef(file: String) = LIB_PREFIX + file

/**
 * 번들 체크를 실제 이미지 목록으로 펼친다 (실행 직전에 호출).
 * 직접 넣은 이미지가 먼저, 그 뒤에 번들 순서대로. 같은 이미지는 한 번만.
 */
fun Scenario.resolveBundles(lib: Library): Scenario =
    copy(steps = steps.map { if (it is FindStep) it.resolveBundles(lib) else it })

fun FindStep.resolveBundles(lib: Library): FindStep {
    if (targetBundles.isEmpty() && anchorBundles.isEmpty()) return this
    fun expand(base: List<Target>, ids: List<String>): List<Target> {
        val seen = base.map { it.image }.toMutableSet()
        val out = base.toMutableList()
        for (id in ids) {
            val b = lib.bundle(id) ?: continue
            for (f in b.images) {
                val ref = libRef(f)
                if (!seen.add(ref)) continue
                out += Target(ref, threshold = b.threshold, color = b.color, captured = lib.image(f)?.captured)
            }
        }
        return out
    }
    return copy(
        targets = expand(targets, targetBundles),
        anchors = expand(anchors, anchorBundles),
        targetBundles = emptyList(),
        anchorBundles = emptyList(),
    )
}

/** 번들 관련 문제 (없는 번들, 빈 번들) */
fun Scenario.bundleProblems(lib: Library): List<String> {
    val out = mutableListOf<String>()
    steps.forEachIndexed { i, st ->
        if (st !is FindStep) return@forEachIndexed
        for (id in st.targetBundles + st.anchorBundles) {
            val b = lib.bundle(id)
            if (b == null) out += "${i + 1}번(${st.title()}): 삭제된 번들을 쓰고 있음"
            else if (b.images.isEmpty()) out += "${i + 1}번(${st.title()}): 번들 '${b.name}' 이 비어 있음"
        }
    }
    return out
}
