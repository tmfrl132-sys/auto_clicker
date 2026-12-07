package com.autoclicker.app.engine

import com.autoclicker.app.model.Humanize
import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.random.Random

/** 딜레이·클릭 위치·누름 시간에 편차를 준다. enabled=false 면 원래 값 그대로. */
class Humanizer(private val cfg: Humanize, private val random: Random = Random.Default) {

    fun delay(ms: Long): Long {
        if (!cfg.enabled || ms <= 0 || cfg.delayJitterPct <= 0) return ms
        val f = 1.0 + (random.nextDouble() * 2 - 1) * cfg.delayJitterPct / 100.0
        return max(0L, (ms * f).roundToLong())
    }

    /** 매칭 박스 안쪽 일부 영역에서 무작위 점. 박스 밖으로는 절대 안 나감. */
    fun pointIn(m: Match, dx: Int, dy: Int): Pair<Int, Int> {
        if (!cfg.enabled || cfg.clickSpreadPct <= 0) return (m.cx + dx) to (m.cy + dy)
        val rx = (m.w / 2) * cfg.clickSpreadPct / 100
        val ry = (m.h / 2) * cfg.clickSpreadPct / 100
        return (m.cx + dx + spread(rx)) to (m.cy + dy + spread(ry))
    }

    fun fixed(x: Int, y: Int): Pair<Int, Int> {
        if (!cfg.enabled) return x to y
        return (x + spread(cfg.fixedJitterPx)) to (y + spread(cfg.fixedJitterPx))
    }

    fun pressMs(): Long {
        if (!cfg.enabled) return 50
        val lo = cfg.pressMinMs.coerceAtLeast(1)
        val hi = cfg.pressMaxMs.coerceAtLeast(lo)
        return if (hi == lo) lo else random.nextLong(lo, hi + 1)
    }

    /** 0 근처에 몰리도록 두 균등분포 평균 사용 (삼각분포). */
    private fun spread(r: Int): Int {
        if (r <= 0) return 0
        val v = (random.nextDouble() + random.nextDouble() - 1.0) * r
        return v.toInt()
    }
}
