package ephyra.app.architecture

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The reader pager item keys must be IDENTITY only. A state term in the key (the merged-bitmap
 * flag shipped there) makes the item swap identity the moment the state flips: Compose tears
 * the page's composition down and rebuilds it as a new item, which can land mid-drag as a
 * blink or a blank page on the page the finger is dragging toward (owner report 2026-12-01:
 * the slide between pages is not always smooth and should cover all pages). The page
 * composable recomposes in place when the bitmap merges; it does not need a new identity to
 * pick it up.
 */
class ReaderPagerItemKeyStabilityTest {

    private fun codeOf(relativePath: String): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relativePath)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile
        }
        throw AssertionError("$relativePath not found from ${File(".").absolutePath}")
    }

    private fun pagerKeyFunction(): String {
        val code = codeOf("feature/reader/src/main/kotlin/ephyra/feature/reader/viewer/pager/ComposePagerReader.kt")
        val start = code.indexOf("private fun getPagerItemKey")
        assertTrue(start != -1, "the pager item key function must stay in ComposePagerReader.kt")
        val end = code.indexOf("\n}", start)
        assertTrue(end != -1, "could not find the end of getPagerItemKey")
        return code.substring(start, end)
    }

    @Test
    fun `the reader pager keys pages on identity, never on load state`() {
        val keyFn = pagerKeyFunction()
        assertFalse(
            keyFn.contains("mergedBitmap"),
            "the pager item key must not read page state: a state term makes the item swap " +
                "identity when the state flips, tearing the page composition down mid-drag.",
        )
        assertTrue(
            keyFn.contains("\"page_\\${item.chapter.chapter.id}_\\${item.index}\""),
            "the ReaderPage key must be the identity form chapter+index.",
        )
    }
}
