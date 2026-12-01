package ephyra.app.architecture

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The grid fast scroller's thumb position is scrollOffset / scrollableRange. The divisor must
 * be the full scrollable range: the first version clamped it ABOVE at 1px (`coerceAtMost(1f)`),
 * so the proportion collapsed to 1 for any scroll and the thumb pinned to the bottom of the
 * track the moment the grid scrolled (owner report 2026-12-01). Same assertion style as
 * `PredictiveBackGateTest.progress maps to a diminishing offset`: the arithmetic form is
 * pinned structurally because no behavioural test can drive a real grid layout here.
 */
class GridFastScrollProportionContractTest {

    private fun codeOf(relativePath: String): List<String> {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relativePath)
            if (candidate.exists()) {
                return candidate.readText()
                    .replace(Regex("/\\\\*.*?\\\\*/", RegexOption.DOT_MATCHES_ALL), "")
                    .lines()
                    .map { it.substringBefore("//").trim() }
                    .filter { it.isNotEmpty() }
            }
            dir = dir.parentFile
        }
        throw AssertionError("$relativePath not found from ${File(".").absolutePath}")
    }

    @Test
    fun `the thumb proportion divides by the full scrollable range, not a 1px-clamped divisor`() {
        val lines = codeOf(
            "presentation-core/src/main/java/ephyra/presentation/core/components/VerticalFastScroller.kt",
        )
        val extra = lines.firstOrNull { it.contains("val extraScrollRange") }
        assertNotNull(extra, "the grid thumb proportion block disappeared from VerticalFastScroller")
        assertTrue(
            extra!!.contains("coerceAtLeast(1f)") && !extra.contains("coerceAtMost"),
            "the scrollable-range divisor must have a 1px FLOOR (coerceAtLeast), not a 1px " +
                "ceiling: a ceiling collapses the proportion to 1 for any scroll and pins the " +
                "thumb to the bottom of the track. Line was: $extra",
        )
        val proportion = lines.firstOrNull { it.contains("val proportion") && it.contains("extraScrollRange") }
        assertNotNull(proportion, "the proportion line disappeared from VerticalFastScroller")
        assertTrue(
            proportion!!.contains("coerceIn(0f, 1f)"),
            "the proportion must be clamped to the track (coerceIn 0..1). Line was: $proportion",
        )
    }
}
