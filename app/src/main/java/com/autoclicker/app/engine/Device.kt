package com.autoclicker.app.engine

import com.autoclicker.app.model.GlobalKind
import com.autoclicker.app.model.Pick
import com.autoclicker.app.model.Target

/** 화면 좌표(px) 기준 매칭 결과. */
data class Match(
    val targetIndex: Int,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val score: Double,
) {
    val cx: Int get() = x + w / 2
    val cy: Int get() = y + h / 2
}

/** 한 장의 화면 캡처 위에서 여러 번 검색 */
interface Finder {
    val width: Int
    val height: Int
    fun find(targets: List<Target>): List<Match>
}

/** 실행기가 쓰는 기기 추상화. 실제 구현은 AccessibilityService, 테스트는 가짜. */
interface Device {
    /** 캡처 1장을 잡고 그 위에서 block 실행. 캡처 실패 시 null */
    suspend fun <R> withFrame(block: (Finder) -> R): R?

    /** 캡처 1장에서 모든 target 의 후보를 찾아 반환 (임계값 통과분만). */
    suspend fun findAll(targets: List<Target>): List<Match>
    suspend fun tap(x: Int, y: Int, pressMs: Long)
    suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long)
    suspend fun global(kind: GlobalKind)
    suspend fun openApp(packageName: String): Boolean
}

fun pickMatch(candidates: List<Match>, pick: Pick): Match? {
    if (candidates.isEmpty()) return null
    return when (pick) {
        Pick.PRIORITY -> candidates.sortedWith(
            compareBy<Match> { it.targetIndex }.thenByDescending { it.score }
        ).first()
        Pick.BEST -> candidates.maxBy { it.score }
        Pick.LEFTMOST -> candidates.sortedWith(compareBy<Match> { it.x }.thenBy { it.y }).first()
        Pick.TOPMOST -> candidates.sortedWith(compareBy<Match> { it.y }.thenBy { it.x }).first()
    }
}
