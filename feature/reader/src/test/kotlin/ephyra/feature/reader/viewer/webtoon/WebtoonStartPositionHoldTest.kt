package ephyra.feature.reader.viewer.webtoon

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pins the start-position hold's decision table. The composable wiring around it (which
 * interactions count as user intent, and that a drift is corrected with an instant snap) is
 * deliberately thin; the contract lives here.
 */
class WebtoonStartPositionHoldTest {

    @Test
    fun `a drift from the start position is corrected while the user has not scrolled`() {
        val hold = WebtoonStartPositionHold()
        hold.onChapter(1L)

        assertTrue(hold.shouldReassert(1L, firstVisibleIndex = 4, targetIndex = 1))
        assertFalse(hold.shouldReassert(1L, firstVisibleIndex = 1, targetIndex = 1))
    }

    @Test
    fun `the user's first scroll intent disarms the hold for the rest of the chapter`() {
        val hold = WebtoonStartPositionHold()
        hold.onChapter(1L)
        hold.onUserScrollIntent()

        assertFalse(hold.shouldReassert(1L, firstVisibleIndex = 4, targetIndex = 1))
    }

    @Test
    fun `re-arming the same chapter does not clear a control the user already took`() {
        val hold = WebtoonStartPositionHold()
        hold.onChapter(1L)
        hold.onUserScrollIntent()
        hold.onChapter(1L)

        assertFalse(hold.shouldReassert(1L, firstVisibleIndex = 4, targetIndex = 1))
    }

    @Test
    fun `a chapter change re-arms the hold`() {
        val hold = WebtoonStartPositionHold()
        hold.onChapter(1L)
        hold.onUserScrollIntent()
        hold.onChapter(2L)

        assertTrue(hold.shouldReassert(2L, firstVisibleIndex = 4, targetIndex = 1))
    }

    @Test
    fun `an unarmed or foreign chapter never reasserts`() {
        val hold = WebtoonStartPositionHold()

        assertFalse(hold.shouldReassert(1L, firstVisibleIndex = 4, targetIndex = 1))

        hold.onChapter(2L)
        assertFalse(hold.shouldReassert(1L, firstVisibleIndex = 4, targetIndex = 1))
    }
}
