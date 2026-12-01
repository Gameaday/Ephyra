package ephyra.app.architecture

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Smart-merge absorbs pages from a BACKGROUND pre-scan that runs while a chapter is still
 * opening. `PagerViewer.onPageAbsorb` fired `checkChapterCompletion` unconditionally for
 * every absorb, so a chapter whose trailing stubs were absorbed presented its merged anchor
 * as the effective last visible page and was marked read the moment it was opened, with
 * zero pages seen (owner report 2026-12-01). The completion check must be gated on the user
 * actually viewing the merged parent page. Pinned structurally because no unit harness can
 * drive a real PagerViewer: it requires a live ReaderActivity.
 */
class PagerAbsorbCompletionGuardContractTest {

    private fun codeOf(relativePath: String): List<String> {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relativePath)
            if (candidate.exists()) {
                return candidate.readText()
                    .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
                    .lines()
                    .map { it.substringBefore("//").trim() }
                    .filter { it.isNotEmpty() }
            }
            dir = dir.parentFile
        }
        throw AssertionError("$relativePath not found from ${File(".").absolutePath}")
    }

    @Test
    fun `absorb-driven completion only fires for the page the user is viewing`() {
        val lines = codeOf(
            "feature/reader/src/main/kotlin/ephyra/feature/reader/viewer/pager/PagerViewer.kt",
        )
        val call = lines.firstOrNull { it.contains("checkChapterCompletion(parentPage") }
        assertNotNull(call, "the absorb completion call disappeared from PagerViewer.onPageAbsorb")
        // The call must sit behind a currentPage == parentPage guard: find the guard in the
        // statements immediately above the call in the stripped, statement-per-line view.
        val callIndex = lines.indexOf(call)
        val window = lines.subList(maxOf(0, callIndex - 4), callIndex)
        val guarded = window.any { it.contains("currentPage == parentPage") }
        assertTrue(
            guarded,
            "checkChapterCompletion in onPageAbsorb must be gated on `currentPage == " +
                "parentPage`; an unconditional call completes an unread chapter during the " +
                "open-time pre-scan. Around the call: $window",
        )
    }
}
