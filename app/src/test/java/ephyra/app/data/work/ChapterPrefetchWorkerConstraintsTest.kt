package ephyra.app.data.work

import androidx.work.NetworkType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pins the constraints and input the durable adjacent-chapter prefetch runs under. The
 * constraints are the retirement condition for the battery-optimization exemption
 * (SEC-003 / `ManifestPrivilegeTest`): the speculative prefetch now runs as a connected,
 * battery-not-low WorkManager job instead of an in-process coroutine Doze can interrupt.
 */
class ChapterPrefetchWorkerConstraintsTest {

    @Test
    fun `prefetch requires a connected network`() {
        val constraints = ChapterPrefetchWorker.buildConstraints()
        assertEquals(NetworkType.CONNECTED, constraints.requiredNetworkType)
    }

    @Test
    fun `prefetch sips battery and never runs on a low battery`() {
        val constraints = ChapterPrefetchWorker.buildConstraints()
        assertTrue(constraints.requiresBatteryNotLow())
    }

    @Test
    fun `request carries the chapter identity and page limit`() {
        val request = ChapterPrefetchWorker.buildRequest(
            sourceId = 7L,
            chapterUrl = "/chapter/1",
            chapterName = "Chapter 1",
            chapterScanlator = "Scan",
            limit = 4,
        )

        val data = request.workSpec.input
        assertEquals(7L, data.getLong("sourceId", -1L))
        assertEquals("/chapter/1", data.getString("chapterUrl"))
        assertEquals(4, data.getInt("limit", -1))
        assertTrue(request.tags.contains(ChapterPrefetchWorker.TAG))
    }
}
