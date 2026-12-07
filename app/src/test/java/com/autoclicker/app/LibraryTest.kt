package com.autoclicker.app

import com.autoclicker.app.model.Bundle
import com.autoclicker.app.model.FindStep
import com.autoclicker.app.model.LibImage
import com.autoclicker.app.model.Library
import com.autoclicker.app.model.Scenario
import com.autoclicker.app.model.ScenarioJson
import com.autoclicker.app.model.Target
import com.autoclicker.app.model.bundleProblems
import com.autoclicker.app.model.resolveBundles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTest {
    private val lib = Library(
        images = listOf(
            LibImage("a.png", "쿠팡", captured = listOf(0f, 0f, .1f, .1f)),
            LibImage("b.png", "하프클럽"),
            LibImage("c.png", "2원"),
        ),
        bundles = listOf(
            Bundle("ads", "광고", listOf("a.png", "b.png"), threshold = 0.85, color = false),
            Bundle("won", "2원", listOf("c.png", "a.png")),
            Bundle("empty", "빈 번들"),
        ),
    )

    @Test fun bundleExpandsInOrderAfterExplicitTargets() {
        val st = FindStep("s1", targets = listOf(Target("img_1.png")), targetBundles = listOf("ads", "won"))
        val r = st.resolveBundles(lib)
        assertEquals(listOf("img_1.png", "lib:a.png", "lib:b.png", "lib:c.png"), r.targets.map { it.image })
        assertEquals(0.85, r.targets[1].threshold, 1e-9)
        assertEquals(false, r.targets[1].color)
        assertEquals(listOf(0f, 0f, .1f, .1f), r.targets[1].captured)
        assertTrue(r.targetBundles.isEmpty())
    }

    @Test fun anchorBundlesExpandSeparately() {
        val st = FindStep("s1", anchorBundles = listOf("ads"), targetBundles = listOf("won"))
        val r = st.resolveBundles(lib)
        assertEquals(listOf("lib:a.png", "lib:b.png"), r.anchors.map { it.image })
        assertEquals(listOf("lib:c.png", "lib:a.png"), r.targets.map { it.image })
    }

    @Test fun bundleOnlyStepIsValidAfterResolve() {
        val s = Scenario("t", steps = listOf(FindStep("s1", targetBundles = listOf("ads"))))
        assertTrue(ScenarioJson.validate(s).none { "찾을 이미지" in it })
        assertTrue(ScenarioJson.validate(s.resolveBundles(lib)).isEmpty())
    }

    @Test fun reportsDeletedAndEmptyBundles() {
        val s = Scenario("t", steps = listOf(FindStep("s1", targetBundles = listOf("gone", "empty", "ads"))))
        val p = s.bundleProblems(lib)
        assertEquals(2, p.size)
        assertTrue(p[0].contains("삭제된 번들"))
        assertTrue(p[1].contains("비어 있음"))
    }
}
