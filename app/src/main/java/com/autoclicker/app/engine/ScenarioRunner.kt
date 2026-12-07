package com.autoclicker.app.engine

import com.autoclicker.app.model.AppStep
import com.autoclicker.app.model.ClickStep
import com.autoclicker.app.model.ClickType
import com.autoclicker.app.model.DelayStep
import com.autoclicker.app.model.FindStep
import com.autoclicker.app.model.GlobalStep
import com.autoclicker.app.model.Humanize
import com.autoclicker.app.model.Next
import com.autoclicker.app.model.Pick
import com.autoclicker.app.model.Scenario
import com.autoclicker.app.model.ScenarioJson
import com.autoclicker.app.model.Step
import com.autoclicker.app.model.SwipeStep
import com.autoclicker.app.model.title
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

sealed class RunResult {
    data class Completed(val iterations: Int) : RunResult()
    data class Stopped(val iterations: Int, val reason: String) : RunResult()
}

/**
 * 시나리오 상태 머신 실행기.
 * - 각 단계는 다음 단계 id 를 돌려주고, null 이면 목록상 다음으로 진행.
 * - 목록 끝 또는 LOOP → 한 반복 종료. STOP → 종료.
 * - 취소는 코루틴 cancel 로.
 */
class ScenarioRunner(
    private val device: Device,
    private val random: Random = Random.Default,
    private val log: (String) -> Unit = {},
) {
    /** 같은 반복 안에서 무한 goto 를 막는 안전장치 */
    var maxStepsPerIteration = 500

    suspend fun run(s: Scenario): RunResult {
        val errs = ScenarioJson.validate(s)
        require(errs.isEmpty()) { errs.joinToString() }

        val h = Humanizer(s.humanize, random)
        val index = s.steps.withIndex().associate { it.value.id to it.index }
        var iteration = 0
        var failedStreak = 0

        while (s.loop == 0 || iteration < s.loop) {
            coroutineContext.ensureActive()
            iteration++
            val iterLabel = "반복 $iteration${if (s.loop > 0) "/${s.loop}" else ""}"
            log("── $iterLabel")
            var pos = 0
            var executed = 0
            var foundInIteration = 0

            while (pos < s.steps.size) {
                coroutineContext.ensureActive()
                if (++executed > maxStepsPerIteration)
                    return RunResult.Stopped(iteration, "한 반복에서 ${maxStepsPerIteration}단계 초과 (순환 링크 확인)")

                val step = s.steps[pos]
                val prefix = "$iterLabel · ${pos + 1}. "
                waitBefore(s.stepGapMs + step.delayBeforeMs, h, "$prefix${step.title()}")
                val (target, found) = execute(step, h, prefix)
                if (found) foundInIteration++

                pos = when (target) {
                    null -> pos + 1
                    Next.LOOP -> s.steps.size
                    Next.STOP -> return RunResult.Stopped(iteration, "종료 단계 도달 (${pos + 1}번)")
                    else -> index.getValue(target)
                }
            }

            val hasFind = s.steps.any { it is FindStep }
            failedStreak = if (hasFind && foundInIteration == 0) failedStreak + 1 else 0
            if (s.maxFailedIterations > 0 && failedStreak >= s.maxFailedIterations)
                return RunResult.Stopped(iteration, "이미지를 ${failedStreak}회 연속 반복에서 못 찾음")
        }
        return RunResult.Completed(iteration)
    }

    /** 단계 하나만 실행 (편집 화면의 ▶ 테스트용). @return 찾음 여부 */
    suspend fun runSingle(step: Step, humanize: Humanize): Boolean {
        val h = Humanizer(humanize, random)
        waitBefore(step.delayBeforeMs, h, step.title())
        return execute(step, h, "").second
    }

    /** 단계 실행 전 대기. 0.3초 이상이면 진행 상황에 표시 */
    private suspend fun waitBefore(ms: Long, h: Humanizer, tag: String) {
        if (ms <= 0) return
        val d = h.delay(ms)
        if (d >= 300) log("$tag: ${"%.1f".format(d / 1000.0)}초 후 실행")
        delay(d)
    }

    /** @return (다음 단계 id, find 성공 여부) */
    private suspend fun execute(step: Step, h: Humanizer, prefix: String): Pair<String?, Boolean> {
        val tag = "$prefix${step.title()}"
        return when (step) {
            is FindStep -> {
                val m = findWithRetry(step, h, tag)
                if (m == null) {
                    log("$tag: 못 찾음")
                    step.onNotFound to false
                } else {
                    log("$tag: 찾음 (${"%.0f".format(m.score * 100)}%)")
                    if (step.click) {
                        repeat(step.clickCount.coerceAtLeast(1)) { i ->
                            if (i > 0) delay(h.delay(120))
                            val (x, y) = step.clickAt?.let { h.fixed(it[0], it[1]) }
                                ?: h.pointIn(m, step.offset[0], step.offset[1])
                            device.tap(x, y, h.pressMs())
                        }
                    }
                    delay(h.delay(step.delayAfterMs))
                    step.next to true
                }
            }
            is ClickStep -> {
                log("$tag (${step.x}, ${step.y})")
                repeat(step.repeat.coerceAtLeast(1)) { i ->
                    if (i > 0) delay(h.delay(150))
                    val (x, y) = clickPoint(step, h)
                    when (step.type) {
                        ClickType.TAP -> device.tap(x, y, h.pressMs())
                        ClickType.DOUBLE -> {
                            device.tap(x, y, h.pressMs()); delay(h.delay(90)); device.tap(x, y, h.pressMs())
                        }
                        ClickType.LONG -> device.tap(x, y, h.delay(800))
                    }
                }
                delay(h.delay(step.delayAfterMs))
                step.next to false
            }
            is SwipeStep -> {
                val (x1, y1) = h.fixed(step.from[0], step.from[1])
                val (x2, y2) = h.fixed(step.to[0], step.to[1])
                log(tag)
                device.swipe(x1, y1, x2, y2, h.delay(step.durationMs).coerceAtLeast(50))
                delay(h.delay(step.delayAfterMs))
                step.next to false
            }
            is DelayStep -> {
                val max = step.maxMs
                val ms = if (max != null && max > step.ms) random.nextLong(step.ms, max + 1) else h.delay(step.ms)
                log("$tag ${"%.1f".format(ms / 1000.0)}초")
                delay(ms)
                step.next to false
            }
            is GlobalStep -> {
                log(tag)
                device.global(step.action)
                delay(h.delay(step.delayAfterMs))
                step.next to false
            }
            is AppStep -> {
                log("$tag ${step.label.ifBlank { step.packageName }}")
                if (!device.openApp(step.packageName)) log("$tag: 실행 실패")
                delay(h.delay(step.delayAfterMs))
                step.next to false
            }
        }
    }

    private fun clickPoint(step: ClickStep, h: Humanizer): Pair<Int, Int> {
        val r = step.randomRadiusPx
        if (r <= 0) return h.fixed(step.x, step.y)
        // 원 안에서 균등 분포
        val d = r * sqrt(random.nextDouble())
        val a = random.nextDouble() * 2 * Math.PI
        return (step.x + (d * cos(a)).toInt()) to (step.y + (d * sin(a)).toInt())
    }

    private suspend fun findWithRetry(step: FindStep, h: Humanizer, tag: String): Match? {
        var attempt = 0
        while (true) {
            val m = findOnce(step, tag)
            if (m != null || attempt >= step.retries) return m
            attempt++
            step.retrySwipe?.let { sw ->
                val (x1, y1) = h.fixed(sw[0], sw[1])
                val (x2, y2) = h.fixed(sw[2], sw[3])
                log("$tag: 스와이프 후 다시 찾기 ($attempt/${step.retries})")
                device.swipe(x1, y1, x2, y2, h.delay(350).coerceAtLeast(150))
            }
            delay(h.delay(step.retryDelayMs))
        }
    }

    /**
     * 기준 이미지가 없으면 일반 검색.
     * 있으면 캡처 1장에서 기준 이미지를 위→아래 순으로 모두 찾고,
     * 각각의 주변(relation)에서 찾을 이미지를 검사해 처음 맞는 줄을 반환.
     */
    private suspend fun findOnce(step: FindStep, tag: String): Match? {
        if (step.anchors.isEmpty()) return pickMatch(device.findAll(step.targets), step.pick)
        return device.withFrame { f ->
            val anchors = orderMatches(f.find(step.anchors), if (step.pick == Pick.LEFTMOST) Pick.LEFTMOST else Pick.TOPMOST)
            var checked = 0
            for (a in anchors) {
                checked++
                val local = step.targets.map { t ->
                    t.copy(roi = Relative.roi(a, step.anchors.getOrNull(a.targetIndex), t, step.relation, f.width, f.height))
                }
                val m = pickMatch(f.find(local), step.pick) ?: continue
                return@withFrame if (step.clickAnchor) a.copy(score = m.score) else m
            }
            if (checked > 0) log("$tag: 기준 이미지 ${checked}개 찾음, 조건 맞는 줄 없음")
            null
        }
    }
}
