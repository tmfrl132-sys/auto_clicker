package com.autoclicker.app.engine

import com.autoclicker.app.model.ClickStep
import com.autoclicker.app.model.DelayStep
import com.autoclicker.app.model.FindStep
import com.autoclicker.app.model.GlobalStep
import com.autoclicker.app.model.Next
import com.autoclicker.app.model.Scenario
import com.autoclicker.app.model.Step
import com.autoclicker.app.model.SwipeStep
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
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
        val errs = com.autoclicker.app.model.ScenarioJson.validate(s)
        require(errs.isEmpty()) { "시나리오 오류: ${errs.joinToString()}" }

        val h = Humanizer(s.humanize, random)
        val index = s.steps.withIndex().associate { it.value.id to it.index }
        var iteration = 0
        var failedStreak = 0

        while (s.loop == 0 || iteration < s.loop) {
            coroutineContext.ensureActive()
            iteration++
            log("── 반복 $iteration${if (s.loop > 0) "/${s.loop}" else ""}")
            var pos = 0
            var executed = 0
            var foundInIteration = 0

            while (pos < s.steps.size) {
                coroutineContext.ensureActive()
                if (++executed > maxStepsPerIteration)
                    return RunResult.Stopped(iteration, "한 반복에서 ${maxStepsPerIteration}단계 초과 (순환 링크 확인)")

                val step = s.steps[pos]
                val (target, found) = execute(step, h)
                if (found) foundInIteration++

                pos = when (target) {
                    null -> pos + 1
                    Next.LOOP -> s.steps.size
                    Next.STOP -> return RunResult.Stopped(iteration, "STOP 단계 도달 [${step.id}]")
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

    /** @return (다음 단계 id, find 성공 여부) */
    private suspend fun execute(step: Step, h: Humanizer): Pair<String?, Boolean> = when (step) {
        is FindStep -> {
            val m = findWithTimeout(step)
            if (m == null) {
                log("[${step.id}] 못 찾음 → ${step.onNotFound ?: "다음"}")
                step.onNotFound to false
            } else {
                val name = step.targets[m.targetIndex].image
                log("[${step.id}] 찾음 $name (${"%.3f".format(m.score)}) @${m.cx},${m.cy}")
                if (step.click) {
                    val (x, y) = h.pointIn(m, step.offset[0], step.offset[1])
                    device.tap(x, y, h.pressMs())
                }
                delay(h.delay(step.delayAfterMs))
                step.next to true
            }
        }
        is ClickStep -> {
            val (x, y) = h.fixed(step.x, step.y)
            log("[${step.id}] 클릭 $x,$y")
            device.tap(x, y, h.pressMs())
            delay(h.delay(step.delayAfterMs))
            step.next to false
        }
        is SwipeStep -> {
            val (x1, y1) = h.fixed(step.from[0], step.from[1])
            val (x2, y2) = h.fixed(step.to[0], step.to[1])
            log("[${step.id}] 스와이프 $x1,$y1 → $x2,$y2")
            device.swipe(x1, y1, x2, y2, h.delay(step.durationMs).coerceAtLeast(50))
            delay(h.delay(step.delayAfterMs))
            step.next to false
        }
        is DelayStep -> {
            val ms = h.delay(step.ms)
            log("[${step.id}] 대기 ${ms}ms")
            delay(ms)
            step.next to false
        }
        is GlobalStep -> {
            log("[${step.id}] ${step.action}")
            device.global(step.action)
            delay(h.delay(step.delayAfterMs))
            step.next to false
        }
    }

    private suspend fun findWithTimeout(step: FindStep): Match? {
        var waited = 0L
        while (true) {
            val m = pickMatch(device.findAll(step.targets), step.pick)
            if (m != null || waited >= step.timeoutMs) return m
            delay(step.pollMs)
            waited += step.pollMs
        }
    }
}
