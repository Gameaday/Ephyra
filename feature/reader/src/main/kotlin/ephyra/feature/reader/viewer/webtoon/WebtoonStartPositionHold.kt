package ephyra.feature.reader.viewer.webtoon

/**
 * Holds a freshly opened webtoon chapter on its resolved start position until the user's first
 * scroll intent in that chapter.
 *
 * [ChapterPositionTracker] positions a chapter exactly once, and that one shot can lose a race
 * the owner reported as "a chapter opened on segment 4 instead of the top": while the chapter's
 * strips are still placeholder-sized, several items fit the viewport at once, and any scroll
 * that settling layout applies before the first image decodes lands the viewport on a later
 * placeholder -- which the real strip heights then lock in. The hold is the counterweight: the
 * resolved start index stays enforced against visible-index drift until the user takes over, so
 * a chapter cannot end up somewhere it was never scrolled to.
 *
 * "User intent" is explicit and enumerated at the call sites: a drag on the list, a slider seek,
 * a volume-key or D-pad step, a tap-zone step, a transition-card return step, and a zoom
 * correction. Programmatic re-layout of the same chapter (page arrivals, filter refreshes) is
 * not intent and is corrected. The hold mirrors [ChapterPositionTracker]'s shape: the decision
 * lives in one plain class, shared by the composable, and unit-tested without a composition.
 */
class WebtoonStartPositionHold {

    private var armedChapterId: Long? = null
    private var userTookControl = false

    /**
     * Re-arms for [chapterId] when it differs from the armed one: a fresh chapter holds its
     * start position again; re-arming the same chapter keeps its current armament, so a
     * mid-chapter rebuild can never re-lock a position the user already took over.
     */
    fun onChapter(chapterId: Long) {
        if (armedChapterId != chapterId) {
            armedChapterId = chapterId
            userTookControl = false
        }
    }

    /** The user expressed scroll intent in the armed chapter; the hold never fires again for it. */
    fun onUserScrollIntent() {
        userTookControl = true
    }

    /**
     * Whether a visible-index change in [chapterId] must be corrected back to [targetIndex]:
     * only while the hold is armed for exactly that chapter, the user has not scrolled, and the
     * visible index has actually drifted.
     */
    fun shouldReassert(chapterId: Long, firstVisibleIndex: Int, targetIndex: Int): Boolean {
        return armedChapterId == chapterId && !userTookControl && firstVisibleIndex != targetIndex
    }
}
