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
}
