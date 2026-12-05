package ephyra.domain.download

import ephyra.domain.chapter.model.Chapter
import ephyra.domain.download.model.Download
import ephyra.domain.download.model.DownloadPage
import ephyra.domain.download.model.needsFreshPageList
import ephyra.domain.manga.model.Manga
import ephyra.source.api.ContentReference
import ephyra.source.api.SourceCapability
import ephyra.source.api.SourceContentItem
import ephyra.source.api.SourceContentUnit
import ephyra.source.api.SourceDescriptor
import ephyra.source.api.SourceGateway
import ephyra.source.api.SourceId
import ephyra.source.api.SourceKind
import ephyra.source.api.SourcePage
import ephyra.source.api.SourceResource
import ephyra.source.api.SourceResult
import ephyra.source.api.SourceSearchRequest
import ephyra.source.api.UnitReference
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DownloadProgressTest {

    private class FakeGateway : SourceGateway {
        override val descriptor = SourceDescriptor(
            id = SourceId("test"),
            displayName = "Test",
            kind = SourceKind.NATIVE,
            revision = 1,
            capabilities = emptySet(),
        )

        override suspend fun search(
            request: SourceSearchRequest,
        ): SourceResult<SourcePage<SourceContentItem>> =
            SourceResult.Unsupported(SourceCapability.SEARCH)

        override suspend fun getDetails(reference: ContentReference): SourceResult<SourceContentItem> =
            SourceResult.Unsupported(SourceCapability.DETAILS)

        override suspend fun getUnits(reference: ContentReference): SourceResult<SourcePage<SourceContentUnit>> =
            SourceResult.Unsupported(SourceCapability.UNITS)

        override suspend fun getResources(reference: UnitReference): SourceResult<List<SourceResource>> =
            SourceResult.Unsupported(SourceCapability.RESOURCES)
    }

    private fun download() = Download(FakeGateway(), Manga.create(), Chapter.create())

    @Test
    fun `an empty page list reports zero progress`() {
        val d = download()

        assertTrue(d.pages.value.isEmpty())
        assertEquals(0, d.progress)
        assertEquals(0, d.totalProgress)
        assertEquals(0, d.downloadedImages)
    }

    @Test
    fun `progress is the mean of the page progresses`() {
        val d = download()

        d.setPages(
            listOf(
                DownloadPage(index = 0, url = "u0", progress = 0),
                DownloadPage(index = 1, url = "u1", progress = 50),
                DownloadPage(index = 2, url = "u2", progress = 100),
            ),
        )

        assertEquals(50, d.progress)
        assertEquals(150, d.totalProgress)
    }

    @Test
    fun `only ready pages count as downloaded`() {
        val d = download()

        d.setPages(
            listOf(
                DownloadPage(index = 0, url = "u0", status = DownloadPage.Status.Ready, progress = 100),
                DownloadPage(index = 1, url = "u1", status = DownloadPage.Status.Downloading, progress = 10),
                DownloadPage(index = 2, url = "u2", status = DownloadPage.Status.Failed),
            ),
        )

        assertEquals(1, d.downloadedImages)
    }

    @Test
    fun `updatePage copies only the addressed page`() {
        val d = download()
        d.setPages(listOf(DownloadPage(index = 0, url = "u0"), DownloadPage(index = 1, url = "u1")))

        d.updatePage(1) { it.copy(progress = 42, status = DownloadPage.Status.Ready) }

        val updated = d.pages.value
        assertEquals(0, updated[0].progress)
        assertEquals(DownloadPage.Status.Queued, updated[0].status)
        assertEquals(42, updated[1].progress)
        assertEquals(DownloadPage.Status.Ready, updated[1].status)
    }

    @Test
    fun `progressFlow emits the derived progress without polling`() = runTest {
        val d = download()
        d.setPages(listOf(DownloadPage(index = 0, url = "u0", progress = 100)))
        val emission = async(start = CoroutineStart.UNDISPATCHED) { d.progressFlow.first() }

        advanceUntilIdle()

        assertEquals(100, emission.await())
    }

    @Test
    fun `a page list with an unresolvable address needs a refetch`() {
        assertTrue(listOf(DownloadPage(index = 0, url = "")).needsFreshPageList("https://example.com"))
        assertFalse(
            listOf(DownloadPage(index = 0, url = "https://example.com/p"))
                .needsFreshPageList("https://example.com"),
        )
    }
}
