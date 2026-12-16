package ephyra.app.architecture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Smart merge changes the open chapter's set of visible pages from a BACKGROUND pre-scan, and
 * the reader settings can change the stub bounds while a chapter is open. The page indicator
 * and the seek bar read `State.totalPages`, a computed property over the pages' hidden flags,
 * which only re-evaluates when a new State instance arrives — so every absorb and every
 * reset must drive the view model (`onVisiblePagesChanged`), and a stub-bounds change must
 * re-run the merge pass over the open chapter from a clean slate. Pinned structurally because
 * no unit harness can drive a real PagerViewer against a live pre-scan; the behavioural half
 * lives in `ViewerNavigationTest`.
 */
class SmartMergeLiveTotalsContractTest {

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

    private fun pagerViewer(): List<String> = codeOf(
        "feature/reader/src/main/kotlin/ephyra/feature/reader/viewer/pager/PagerViewer.kt",
    )

    private fun readerViewModel(): List<String> = codeOf(
        "feature/reader/src/main/kotlin/ephyra/feature/reader/ReaderViewModel.kt",
    )

    @Test
    fun `every visible-set mutation in PagerViewer drives onVisiblePagesChanged`() {
        val lines = pagerViewer()
        // The mutation sites: merged absorb, split insert and the smart-merge toggle-off
        // reset (the bounds re-scan fun is pinned by its own test). The drive sites: the
        // absorb posts, the split, the toggle-off reset, the bounds re-scan and the
        // page-filter refresh. Both counts are pinned so a new mutation site cannot ship
        // silently without its drive — and the drive count cannot drift either. Exact
        // match on the drive, so the declaration line can never pass for a call.
        val mutationCount = lines.count {
            it.contains("_itemsState.update") ||
                it.contains("pages?.let(::resetSmartMergeState)")
        }
        assertEquals(3, mutationCount, "visible-set mutation sites moved; update this pin and check every site drives")
        val driveCount = lines.count { it == "notifyVisiblePagesChanged()" }
        assertEquals(
            5,
            driveCount,
            "notifyVisiblePagesChanged() drive sites moved; update this pin and re-check the totals",
        )
        assertTrue(
            driveCount >= mutationCount,
            "PagerViewer has $mutationCount visible-set mutation sites but only $driveCount " +
                "notifyVisiblePagesChanged() drives; a missed drive leaves the page indicator " +
                "showing a stale total until the next page turn",
        )
        val filtered = lines.firstOrNull { it.contains("onPageFiltered = {") }
        assertNotNull(filtered, "the page-filter refresh callback disappeared from setChapters")
        val filteredIndex = lines.indexOf(filtered)
        val filteredBody = lines.subList(filteredIndex, filteredIndex + 5)
        assertTrue(
            filteredBody.any { it.contains("notifyVisiblePagesChanged()") },
            "a page filter changes the visible set; the refresh must drive the totals",
        )
    }

    @Test
    fun `the absorb drive is the view model's onVisiblePagesChanged`() {
        val lines = pagerViewer()
        val drive = lines.firstOrNull { it.contains("fun notifyVisiblePagesChanged()") }
        assertNotNull(drive, "the notify helper disappeared from PagerViewer")
        val body = lines.firstOrNull { it.contains("activity.viewModel.onVisiblePagesChanged()") }
        assertNotNull(
            body,
            "notifyVisiblePagesChanged must call the view model's onVisiblePagesChanged; " +
                "any other channel would bypass the UDF state",
        )
    }

    @Test
    fun `a stub-bounds change re-scans the open chapter from a clean slate`() {
        val lines = pagerViewer()
        val observes = lines.firstOrNull { it.contains("smartMergeBoundsChanges(mangaId)") }
        assertNotNull(
            observes,
            "PagerViewer must observe the stub-bounds preferences; without it a bounds change " +
                "only applies after the chapter is reopened",
        )
        val resetFirst = lines.indexOf(lines.firstOrNull { it.contains("fun resetAndRescanSmartCombine()") })
        assertTrue(resetFirst != -1, "the bounds reset fun disappeared from PagerViewer")
        val body = lines.subList(resetFirst, resetFirst + 12)
        assertTrue(
            body.any { it.contains("resetSmartMergeState(pages)") } &&
                body.indexOfFirst { it.contains("resetSmartMergeState(pages)") } <
                body.indexOfFirst { it.contains("launchSmartCombinePreScan(pages)") },
            "the re-scan must reset the previous pass's merges BEFORE relaunching; the " +
                "pre-scan only ever merges, so tightening the bounds cannot un-merge otherwise",
        )
    }

    @Test
    fun `the state epoch exists and the computed totals still count only visible pages`() {
        val lines = readerViewModel()
        assertNotNull(
            lines.firstOrNull { it.contains("val visiblePageEpoch: Int = 0") },
            "State.visiblePageEpoch is the recomposition driver for the computed totals",
        )
        assertNotNull(
            lines.firstOrNull { it.contains("fun onVisiblePagesChanged()") },
            "the view model drive disappeared",
        )
        val total = lines.firstOrNull { it.contains("get() = currentChapter?.pages?.count { !it.isHidden } ?: -1") }
        assertNotNull(
            total,
            "State.totalPages must stay a computed count of visible pages; caching it in the " +
                "State would desynchronize from the pages' hidden flags",
        )
    }

    @Test
    fun `the dead single-argument onPageAbsorb overload stays deleted`() {
        assertTrue(
            pagerViewer().none { it.contains("fun onPageAbsorb(page: ReaderPage)") },
            "the single-argument absorb overload is dead code without the absorbed-page guard; " +
                "re-adding it would let a mid-reset absorb fold away a live page",
        )
    }
}
