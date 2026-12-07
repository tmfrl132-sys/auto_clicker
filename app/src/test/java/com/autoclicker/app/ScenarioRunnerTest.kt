package com.autoclicker.app

import com.autoclicker.app.engine.Device
import com.autoclicker.app.engine.Humanizer
import com.autoclicker.app.engine.Match
import com.autoclicker.app.engine.RunResult
import com.autoclicker.app.engine.ScenarioRunner
import com.autoclicker.app.engine.pickMatch
import com.autoclicker.app.model.AppStep
import com.autoclicker.app.model.ClickStep
import com.autoclicker.app.model.ClickType
import com.autoclicker.app.model.DelayStep
import com.autoclicker.app.model.FindStep
import com.autoclicker.app.model.GlobalKind
import com.autoclicker.app.model.Scenario
import com.autoclicker.app.model.unlink
import com.autoclicker.app.model.withCommon
import com.autoclicker.app.model.GlobalStep
import com.autoclicker.app.model.Humanize
import com.autoclicker.app.model.Pick
import com.autoclicker.app.model.ScenarioJson
import com.autoclicker.app.model.Target
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** 화면에 보이는 이미지(파일명+roi 왼쪽 경계로 구분)를 지정할 수 있는 가짜 기기 */
class FakeDevice : Device {
    /** 현재 화면에 있는 것: image -> 화면상 x 좌표 목록 (화면 폭 1000 가정) */
    var screen: Map<String, List<Int>> = emptyMap()
    val actions = mutableListOf<String>()

    override suspend fun findAll(targets: List<Target>): List<Match> =
        targets.flatMapIndexed { i, t ->
            (screen[t.image] ?: emptyList())
                .filter { x -> x >= t.roi[0] * 1000 && x < t.roi[2] * 1000 }
                .map { x -> Match(i, x, 100, 40, 20, 0.95) }
        }

    override suspend fun tap(x: Int, y: Int, pressMs: Long) { actions += "tap" }
    override suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long) { actions += "swipe" }
    override suspend fun global(kind: GlobalKind) { actions += kind.name }
    override suspend fun openApp(packageName: String): Boolean { actions += "open:$packageName"; return true }
}

class ScenarioRunnerTest {

    private fun sample(name: String) =
        ScenarioJson.parse(File("../samples/$name/scenario.json").readText())

    private fun noJitter(s: com.autoclicker.app.model.Scenario) =
        s.copy(humanize = Humanize(enabled = false), stepGapMs = 0)

    @Test fun samplesAreValid() {
        for (n in listOf("2won", "2won_improved")) {
            val errs = ScenarioJson.validate(sample(n))
            assertTrue("$n: $errs", errs.isEmpty())
        }
    }

    @Test fun validateCatchesBrokenLink() {
        val s = sample("2won")
        val broken = s.copy(steps = s.steps.map {
            if (it.id == "s9") (it as com.autoclicker.app.model.GlobalStep).copy(next = "nope") else it
        })
        assertTrue(ScenarioJson.validate(broken).any { "9번" in it && "없는 단계" in it })
    }

    @Test fun faithfulFlow_found2won_clicksYellow_thenDelay_thenBackTwice() = runTest {
        val dev = FakeDevice().apply {
            screen = mapOf("mission.png" to listOf(100), "2won_get.png" to listOf(300), "2won_yellow.png" to listOf(500))
        }
        val s = noJitter(sample("2won")).copy(loop = 1)
        val r = ScenarioRunner(dev).run(s)
        assertEquals(RunResult.Completed(1), r)
        // s1 탭, s2 탭, s6 탭, 뒤로 x2
        assertEquals(listOf("tap", "tap", "tap", "BACK", "BACK"), dev.actions)
    }

    @Test fun faithfulFlow_nothingFound_goesStraightToBack() = runTest {
        val dev = FakeDevice()
        val s = noJitter(sample("2won")).copy(loop = 2, maxFailedIterations = 0)
        ScenarioRunner(dev).run(s)
        assertEquals(listOf("BACK", "BACK", "BACK", "BACK"), dev.actions)
    }

    @Test fun stopsAfterConsecutiveFailedIterations() = runTest {
        val dev = FakeDevice()
        val s = noJitter(sample("2won")).copy(loop = 50, maxFailedIterations = 3)
        val r = ScenarioRunner(dev).run(s)
        assertTrue(r is RunResult.Stopped && r.iterations == 3)
    }

    @Test fun splitRoi_leftHalfFirst() = runTest {
        // 즉시2원이 오른쪽(700)에만 있으면 s3(왼쪽) 실패 → s4 → s5(오른쪽) 성공
        val logs = mutableListOf<String>()
        val dev = FakeDevice().apply { screen = mapOf("instant2.png" to listOf(700)) }
        ScenarioRunner(dev, log = { logs += it }).run(noJitter(sample("2won")).copy(loop = 1))
        assertTrue(logs.any { it.endsWith("3. 이미지 검색: 못 찾음") })
        assertTrue(logs.any { "5. 이미지 검색: 찾음" in it })
    }

    @Test fun improved_priorityOrderMatchesFaithful() {
        val ms = listOf(
            Match(3, 700, 0, 10, 10, 0.99), // 오른쪽 즉시2원
            Match(1, 100, 0, 10, 10, 0.91), // 왼쪽 즉시2원
        )
        assertEquals(1, pickMatch(ms, Pick.PRIORITY)!!.targetIndex)
        assertEquals(3, pickMatch(ms, Pick.BEST)!!.targetIndex)
        assertEquals(100, pickMatch(ms, Pick.LEFTMOST)!!.x)
    }

    @Test fun delayStepUsesVirtualTime() = runTest {
        val dev = FakeDevice().apply { screen = mapOf("2won_get.png" to listOf(300), "2won_yellow.png" to listOf(500)) }
        val s = noJitter(sample("2won")).copy(loop = 1)
        ScenarioRunner(dev).run(s)
        // s2(300) + s6(300) + delay 6000 + back 500 x2
        assertEquals(7600, currentTime)
    }

    @Test fun humanizerStaysInBounds() {
        val h = Humanizer(Humanize(delayJitterPct = 15, clickSpreadPct = 30), Random(1))
        val m = Match(0, 100, 200, 100, 40, 0.9)
        repeat(1000) {
            val d = h.delay(5000)
            assertTrue(d in 4250..5750)
            val (x, y) = h.pointIn(m, 0, 0)
            assertTrue(x in 135..165 && y in 214..226)
            assertTrue(h.pressMs() in 40..110)
        }
    }

    @Test fun findRetriesThenSucceeds() = runTest {
        var calls = 0
        val dev = object : Device by FakeDevice() {
            override suspend fun findAll(targets: List<Target>): List<Match> =
                if (++calls < 3) emptyList() else listOf(Match(0, 10, 10, 20, 20, 0.95))
        }
        val step = FindStep("a", targets = listOf(Target("x.png")), retries = 5, retryDelayMs = 500, click = false)
        val found = ScenarioRunner(dev).runSingle(step, Humanize(enabled = false))
        assertTrue(found)
        assertEquals(3, calls)
        assertEquals(1000 + 300, currentTime) // 재시도 2번 * 500 + 성공 후 대기 300
    }

    @Test fun findRetriesExhausted() = runTest {
        val dev = FakeDevice()
        val step = FindStep("a", targets = listOf(Target("x.png")), retries = 2, retryDelayMs = 400)
        assertTrue(!ScenarioRunner(dev).runSingle(step, Humanize(enabled = false)))
        assertEquals(800, currentTime)
    }

    @Test fun findClicksFixedPointAndCount() = runTest {
        val taps = mutableListOf<Pair<Int, Int>>()
        val dev = object : Device by FakeDevice() {
            override suspend fun findAll(targets: List<Target>) = listOf(Match(0, 10, 10, 20, 20, 0.95))
            override suspend fun tap(x: Int, y: Int, pressMs: Long) { taps += x to y }
        }
        val step = FindStep("a", targets = listOf(Target("x.png")), clickAt = listOf(500, 900), clickCount = 3)
        ScenarioRunner(dev).runSingle(step, Humanize(enabled = false))
        assertEquals(List(3) { 500 to 900 }, taps)
    }

    @Test fun clickTypes() = runTest {
        val presses = mutableListOf<Long>()
        val dev = object : Device by FakeDevice() {
            override suspend fun tap(x: Int, y: Int, pressMs: Long) { presses += pressMs }
        }
        val r = ScenarioRunner(dev)
        val h = Humanize(enabled = false)
        r.runSingle(ClickStep("a", type = ClickType.DOUBLE, repeat = 2), h)
        assertEquals(4, presses.size)
        presses.clear()
        r.runSingle(ClickStep("b", type = ClickType.LONG), h)
        assertEquals(listOf(800L), presses)
    }

    @Test fun delayRangeWithinBounds() = runTest {
        val r = ScenarioRunner(FakeDevice(), Random(3))
        repeat(20) {
            val before = currentTime
            r.runSingle(DelayStep("d", ms = 2000, maxMs = 4000), Humanize())
            assertTrue((currentTime - before) in 2000..4000)
        }
    }

    @Test fun validateNewFields() {
        val s = Scenario("t", steps = listOf(
            FindStep("a"), AppStep("b"), DelayStep("c", ms = 500, maxMs = 100),
        ))
        val e = ScenarioJson.validate(s)
        assertTrue(e.any { "찾을 이미지" in it })
        assertTrue(e.any { "앱" in it })
        assertTrue(e.any { "최대" in it })
    }

    @Test fun unlinkOnDelete() {
        val a = FindStep("a", targets = listOf(Target("x")), next = "b", onNotFound = "b")
        val u = a.unlink("b") as FindStep
        assertEquals(null, u.next); assertEquals(null, u.onNotFound)
    }

    @Test fun roundTripJson() {
        val s = sample("2won_improved")
        assertEquals(s, ScenarioJson.parse(ScenarioJson.encode(s)))
    }

    @Test fun stepGapAndDelayBeforeApplied() = runTest {
        val dev = FakeDevice().apply { screen = mapOf("2won_get.png" to listOf(300), "2won_yellow.png" to listOf(500)) }
        val base = noJitter(sample("2won")).copy(loop = 1)
        // 실행되는 단계: s1(실패) s2 s6 s7 s8 s9 = 6개 → 간격 500 × 6 = 3000 추가
        val withGap = base.copy(stepGapMs = 500, steps = base.steps.map {
            if (it.id == "s8") it.withCommon(delayBeforeMs = 1000) else it
        })
        ScenarioRunner(dev).run(withGap)
        assertEquals(7600 + 3000 + 1000, currentTime)
    }

    @Test fun failedFindStillWaitsGap() = runTest {
        val s = Scenario("t", loop = 1, stepGapMs = 500, maxFailedIterations = 0, humanize = Humanize(enabled = false),
            steps = listOf(FindStep("a", targets = listOf(Target("x.png"))), FindStep("b", targets = listOf(Target("y.png")))))
        ScenarioRunner(FakeDevice()).run(s)
        assertEquals(1000, currentTime) // 둘 다 실패해도 단계마다 0.5초
    }

    @Test fun singleTestHonorsDelayBefore() = runTest {
        ScenarioRunner(FakeDevice()).runSingle(GlobalStep("g", delayBeforeMs = 700, delayAfterMs = 0), Humanize(enabled = false))
        assertEquals(700, currentTime)
    }
}
