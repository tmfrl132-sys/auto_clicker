package com.autoclicker.app.engine

import com.autoclicker.app.model.Relation
import com.autoclicker.app.model.Target

/**
 * 기준 이미지(앵커) 위치를 바탕으로 찾을 이미지의 검색 영역(비율 roi)을 계산.
 * 예: 쿠팡 아이콘이 (x,y,w,h)에 있으면 RIGHT = 아이콘 오른쪽 끝 ~ 화면 끝, 아이콘 높이 ±50% 띠.
 */
object Relative {

    fun roi(anchor: Match, anchorTarget: Target?, target: Target, rel: Relation, sw: Int, sh: Int): List<Float> {
        val a = anchor
        val bandTop = a.y - a.h * 0.5
        val bandBottom = a.y + a.h * 1.5
        val box: List<Double> = when (rel) {
            Relation.RIGHT -> listOf((a.x + a.w).toDouble(), bandTop, sw.toDouble(), bandBottom)
            Relation.LEFT -> listOf(0.0, bandTop, a.x.toDouble(), bandBottom)
            Relation.ROW -> listOf(0.0, bandTop, sw.toDouble(), bandBottom)
            Relation.BELOW -> listOf(a.x - a.w * 0.5, (a.y + a.h).toDouble(), a.x + a.w * 1.5, a.y + a.h * 4.0)
            Relation.CAPTURED -> {
                val ac = anchorTarget?.captured
                val tc = target.captured
                if (ac == null || tc == null) {
                    listOf((a.x + a.w).toDouble(), bandTop, sw.toDouble(), bandBottom)
                } else {
                    // 캡처 당시 기준→대상 위치 차이를 그대로 적용, 대상 크기만큼 여유
                    val dx = (tc[0] - ac[0]) * sw; val dy = (tc[1] - ac[1]) * sh
                    val tw = (tc[2] - tc[0]) * sw; val th = (tc[3] - tc[1]) * sh
                    val x0 = a.x + dx; val y0 = a.y + dy
                    listOf((x0 - tw).toDouble(), (y0 - th).toDouble(), (x0 + tw * 2).toDouble(), (y0 + th * 2).toDouble())
                }
            }
        }
        val (l, t, r, b) = box
        val L = (l / sw).coerceIn(0.0, 1.0).toFloat()
        val T = (t / sh).coerceIn(0.0, 1.0).toFloat()
        var R = (r / sw).coerceIn(0.0, 1.0).toFloat()
        var B = (b / sh).coerceIn(0.0, 1.0).toFloat()
        if (R <= L) R = (L + 0.001f).coerceAtMost(1f)
        if (B <= T) B = (T + 0.001f).coerceAtMost(1f)
        return listOf(L, T, R, B)
    }

    /**
     * 반대 방향: 찾을 이미지(target) 위치에서 기준 이미지가 있을 수 있는 영역 (비율 roi).
     * roi() 조건을 만족하는 기준 이미지를 모두 포함하도록 넉넉하게 잡고, 최종 판정은 roi()로 다시 확인한다.
     * @param ah 기준 이미지 높이 추정치(px)
     */
    fun anchorRoi(t: Match, rel: Relation, ah: Double, sw: Int, sh: Int): List<Float>? {
        val box: List<Double> = when (rel) {
            Relation.RIGHT -> listOf(0.0, t.y + t.h - 1.5 * ah, (t.x + 1).toDouble(), t.y + 1.5 * ah)
            Relation.LEFT -> listOf((t.x + t.w - 1).toDouble(), t.y + t.h - 1.5 * ah, sw.toDouble(), t.y + 1.5 * ah)
            Relation.ROW -> listOf(0.0, t.y + t.h - 1.5 * ah, sw.toDouble(), t.y + 1.5 * ah)
            Relation.BELOW -> listOf(0.0, t.y + t.h - 4.0 * ah - ah, sw.toDouble(), (t.y + 1).toDouble())
            Relation.CAPTURED -> return null
        }
        val (l, tp, r, b) = box
        val L = (l / sw).coerceIn(0.0, 1.0).toFloat(); val T = (tp / sh).coerceIn(0.0, 1.0).toFloat()
        val R = (r / sw).coerceIn(0.0, 1.0).toFloat(); val B = (b / sh).coerceIn(0.0, 1.0).toFloat()
        if (R - L < 0.002f || B - T < 0.002f) return null
        return listOf(L, T, R, B)
    }

    /** 매치 박스가 비율 roi 안에 있는지 (반올림 여유 2px) */
    fun inside(m: Match, roi: List<Float>, sw: Int, sh: Int): Boolean =
        m.x >= roi[0] * sw - 2 && m.y >= roi[1] * sh - 2 &&
            m.x + m.w <= roi[2] * sw + 2 && m.y + m.h <= roi[3] * sh + 2

    /** 두 비율 roi 의 교집합 (없으면 null) */
    fun intersect(a: List<Float>, b: List<Float>): List<Float>? {
        val l = maxOf(a[0], b[0]); val t = maxOf(a[1], b[1]); val r = minOf(a[2], b[2]); val bt = minOf(a[3], b[3])
        return if (r - l < 0.002f || bt - t < 0.002f) null else listOf(l, t, r, bt)
    }
}
