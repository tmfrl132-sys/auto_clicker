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
import com.autoclicker.app.model.images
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

    /** 위치까지 지정한 이미지 (화면 1000×2000). 스와이프하면 y 이동 */
    data class Item(val image: String, val x: Int, val y: Int, val w: Int = 100, val h: Int = 60)
    var items: List<Item> = emptyList()
    val taps = mutableListOf<Pair<Int, Int>>()

    private fun find(targets: List<Target>): List<Match> =
        targets.flatMapIndexed { i, t ->
            (screen[t.image] ?: emptyList())
                .filter { x -> x >= t.roi[0] * 1000 && x < t.roi[2] * 1000 }
                .map { x -> Match(i, x, 100, 40, 20, 0.95) } +
            items.filter {
                it.image == t.image && it.x >= t.roi[0] * 1000 && it.y >= t.roi[1] * 2000 &&
                    it.x + it.w <= t.roi[2] * 1000 && it.y + it.h <= t.roi[3] * 2000 && it.y >= 0 && it.y + it.h <= 2000
            }.map { Match(i, it.x, it.y, it.w, it.h, 0.95) }
        }

    override suspend fun findAll(targets: List<Target>): List<Match> = find(targets)

    override suspend fun <R> withFrame(block: (com.autoclicker.app.engine.Finder) -> R): R? =
        block(object : com.autoclicker.app.engine.Finder {
            override val width = 1000
            override val height = 2000
            override fun find(targets: List<Target>) = this@FakeDevice.find(targets)
        })

    override suspend fun tap(x: Int, y: Int, pressMs: Long) { actions += "tap"; taps += x to y }
    override suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long) {
        actions += "swipe"
        val dy = y2 - y1
        items = items.map { it.copy(y = it.y + dy) }
    }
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

    // 쿠팡/하프클럽 미션 목록 재현: 아이콘(x=60) 오른쪽(x=660)에 2원 또는 참여완료
    private fun missionList() = listOf(
        FakeDevice.Item("coupang.png", 60, 600, 150, 150),
        FakeDevice.Item("done.png", 660, 640, 180, 80),      // 쿠팡 줄: 참여완료
        FakeDevice.Item("won.png", 660, 850, 180, 80),       // WON 줄: 2원 있지만 기준 이미지 아님
        FakeDevice.Item("halfclub.png", 60, 1030, 150, 150),
        FakeDevice.Item("2won.png", 660, 1060, 180, 80),     // 하프클럽 줄: 2원
    )

    private fun anchorStep(retries: Int = 0, swipe: List<Int>? = null, clickAnchor: Boolean = false) = FindStep(
        "a", targets = listOf(Target("2won.png")),
        anchors = listOf(Target("coupang.png"), Target("halfclub.png")),
        retries = retries, retryDelayMs = 500, retrySwipe = swipe, clickAnchor = clickAnchor, delayAfterMs = 0,
    )

    @Test fun anchorSkipsDoneRowAndClicksNextRow2won() = runTest {
        val dev = FakeDevice().apply { items = missionList() }
        assertTrue(ScenarioRunner(dev).runSingle(anchorStep(), Humanize(enabled = false)))
        assertEquals(listOf(750 to 1100), dev.taps) // 하프클럽 줄 2원 중심
    }

    @Test fun anchorIgnores2wonNotInAnchorRow() = runTest {
        // 기준 이미지 줄엔 참여완료뿐, 다른 줄에 2원 → 못 찾음
        val dev = FakeDevice().apply {
            items = listOf(
                FakeDevice.Item("coupang.png", 60, 600, 150, 150),
                FakeDevice.Item("done.png", 660, 640, 180, 80),
                FakeDevice.Item("2won.png", 660, 1300, 180, 80),
            )
        }
        assertTrue(!ScenarioRunner(dev).runSingle(anchorStep(), Humanize(enabled = false)))
        assertTrue(dev.taps.isEmpty())
    }

    @Test fun anchorClickAnchorOption() = runTest {
        val dev = FakeDevice().apply { items = missionList() }
        ScenarioRunner(dev).runSingle(anchorStep(clickAnchor = true), Humanize(enabled = false))
        assertEquals(listOf(135 to 1105), dev.taps) // 하프클럽 아이콘 중심
    }

    @Test fun swipeRetryScrollsUntilFound() = runTest {
        // 처음 화면엔 쿠팡(참여완료)만, 하프클럽 줄은 화면 아래(y=3400) → 800px 스와이프 2번 후 보임
        val dev = FakeDevice().apply {
            items = listOf(
                FakeDevice.Item("coupang.png", 60, 600, 150, 150),
                FakeDevice.Item("done.png", 660, 640, 180, 80),
                FakeDevice.Item("halfclub.png", 60, 3400, 150, 150),
                FakeDevice.Item("2won.png", 660, 3430, 180, 80),
            )
        }
        val found = ScenarioRunner(dev).runSingle(
            anchorStep(retries = 5, swipe = listOf(500, 1800, 500, 1000)), Humanize(enabled = false),
        )
        assertTrue(found)
        assertEquals(2, dev.actions.count { it == "swipe" })
        assertEquals("tap", dev.actions.last())
    }

    @Test fun relativeRoiRightBand() {
        val roi = com.autoclicker.app.engine.Relative.roi(
            Match(0, 60, 600, 150, 150, 0.9), null, Target("x"), com.autoclicker.app.model.Relation.RIGHT, 1000, 2000)
        assertEquals(listOf(0.21f, 0.2625f, 1f, 0.4125f), roi)
    }

    @Test fun scanTopToBottomToleratesFewPixelOffsets() {
        // 같은 줄(높이 80)의 두 버튼: 오른쪽 것이 3px 위에 있어도 왼쪽 것이 먼저
        val ms = listOf(
            Match(0, 700, 597, 180, 80, 0.95), // 1줄 오른쪽 (살짝 위)
            Match(0, 100, 600, 180, 80, 0.95), // 1줄 왼쪽
            Match(0, 100, 900, 180, 80, 0.99), // 2줄
        )
        val o = com.autoclicker.app.engine.orderMatches(ms, Pick.TOPMOST)
        assertEquals(listOf(100 to 600, 700 to 597, 100 to 900), o.map { it.x to it.y })
    }

    @Test fun scanLeftToRight() {
        val ms = listOf(
            Match(0, 702, 100, 180, 80, 0.95),
            Match(0, 700, 900, 180, 80, 0.95),
            Match(0, 100, 1500, 180, 80, 0.95),
        )
        val o = com.autoclicker.app.engine.orderMatches(ms, Pick.LEFTMOST)
        assertEquals(listOf(100 to 1500, 702 to 100, 700 to 900), o.map { it.x to it.y })
    }

    @Test fun singleFindStepReplacesSplitRoi() = runTest {
        // 화면을 반씩 나눈 두 단계 대신, 한 단계 + 왼→오 스캔으로 왼쪽 것부터 클릭
        val dev = FakeDevice().apply {
            items = listOf(FakeDevice.Item("instant2.png", 700, 500), FakeDevice.Item("instant2.png", 100, 520))
        }
        val step = FindStep("a", targets = listOf(Target("instant2.png")), pick = Pick.LEFTMOST, delayAfterMs = 0)
        ScenarioRunner(dev).runSingle(step, Humanize(enabled = false))
        assertEquals(listOf(150 to 550), dev.taps)
    }

    @Test fun imagesIncludeAnchors() {
        val s = Scenario("t", steps = listOf(
            FindStep("a", targets = listOf(Target("img_2won.png")), anchors = listOf(Target("img_coupang.png"))),
        ))
        assertEquals(setOf("img_2won.png", "img_coupang.png"), s.images())
    }
}

class TargetFirstTest {
    private fun step(targetFirst: Boolean, anchors: Int = 1) = FindStep(
        "s1", targets = listOf(Target("2won.png")),
        anchors = (0 until anchors).map { Target(if (it == 0) "coupang.png" else "ad$it.png") },
        targetFirst = targetFirst, delayAfterMs = 0,
    )

    /** 찾을 이미지 먼저: 결과가 기준 먼저와 같아야 함 (참여완료 줄 건너뛰고, 기준 없는 줄의 2원 무시) */
    @Test fun sameResultBothOrders() = kotlinx.coroutines.test.runTest {
        for (tf in listOf(true, false)) {
            val dev = FakeDevice()
            dev.items = listOf(
                FakeDevice.Item("2won.png", 800, 100),            // 광고 아이콘 없는 줄 → 무시
                FakeDevice.Item("coupang.png", 50, 400),          // 참여완료 줄 (2원 없음)
                FakeDevice.Item("coupang.png", 50, 700),
                FakeDevice.Item("2won.png", 800, 700),            // 👉
                FakeDevice.Item("coupang.png", 50, 1000),
                FakeDevice.Item("2won.png", 800, 1000),
            )
            assertTrue(ScenarioRunner(dev).runSingle(step(tf, anchors = 25), com.autoclicker.app.model.Humanize(enabled = false)))
            assertEquals("targetFirst=$tf", listOf(850 to 730), dev.taps)
        }
    }

    /** 2원이 화면에 없으면 기준 이미지는 검색하지 않음 */
    @Test fun skipsAnchorsWhenNoTarget() = kotlinx.coroutines.test.runTest {
        var searched = 0
        val f = object : com.autoclicker.app.engine.Finder {
            override val width = 1000
            override val height = 2000
            override fun find(targets: List<Target>): List<Match> { searched += targets.size; return emptyList() }
        }
        assertEquals(null, com.autoclicker.app.engine.Search.find(f, step(true, anchors = 25)))
        assertEquals(1, searched)
    }

    /** 기준 이미지 검색은 2원 줄 근처 띠로 제한됨 */
    @Test fun anchorSearchLimitedToRowBand() = kotlinx.coroutines.test.runTest {
        val rois = mutableListOf<List<Float>>()
        val f = object : com.autoclicker.app.engine.Finder {
            override val width = 1000
            override val height = 2000
            override fun find(targets: List<Target>): List<Match> {
                if (targets.first().image == "2won.png") return listOf(Match(0, 800, 1000, 100, 60, 0.95))
                rois += targets.map { it.roi }; return emptyList()
            }
        }
        com.autoclicker.app.engine.Search.find(f, step(true, anchors = 3))
        assertEquals(3, rois.size)
        rois.forEach { r -> assertTrue(r.toString(), r[2] <= 0.81f && (r[3] - r[1]) * 2000 < 700) }
    }
}
