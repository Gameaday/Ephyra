package ephyra.feature.reader.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pins the render-version seam that makes a background smart-merge write invalidate the page
 * in place. Before this, `mergedBitmap` was a plain `@Volatile var` read directly in composition,
 * so an absorbed stub's merge only appeared after a navigation recomposed the page (owner report).
 */
class PageResourceRenderVersionTest {

    @Test
    fun `bump advances the render version`() {
        val resource = PageResource()
        val initial = resource.renderVersion.value

        resource.bumpRenderVersion()

        assertEquals(initial + 1, resource.renderVersion.value)
    }

    @Test
    fun `clearing the merged bitmap bumps the render version`() {
        val resource = PageResource()
        val initial = resource.renderVersion.value

        resource.clearMergedBitmap()

        assertEquals(initial + 1, resource.renderVersion.value)
    }

    @Test
    fun `clearing the loaded image bumps the render version`() {
        val resource = PageResource()
        val initial = resource.renderVersion.value

        resource.clearLoadedImage()

        assertTrue(resource.renderVersion.value > initial)
    }
}
