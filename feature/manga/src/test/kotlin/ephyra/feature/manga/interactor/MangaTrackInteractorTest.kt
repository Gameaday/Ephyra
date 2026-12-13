package ephyra.feature.manga.interactor

import ephyra.core.common.preference.Preference
import ephyra.domain.manga.model.Manga
import ephyra.domain.track.interactor.AddTracks
import ephyra.domain.track.interactor.GetTracks
import ephyra.domain.track.interactor.MatchUnlinkedManga
import ephyra.domain.track.interactor.RefreshCanonicalMetadata
import ephyra.domain.track.interactor.RefreshTracks
import ephyra.domain.track.interactor.TrackChapter
import ephyra.domain.track.model.AutoTrackState
import ephyra.domain.track.model.Track
import ephyra.domain.track.service.TrackPreferences
import ephyra.domain.track.service.TrackerManager
import ephyra.source.api.LegacySourceGateway
import ephyra.source.api.SourceGateway
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.online.HttpSource
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MangaTrackInteractorTest {

    private val getTracks: GetTracks = mockk(relaxed = true)
    private val addTracks: AddTracks = mockk(relaxed = true)
    private val refreshCanonical: RefreshCanonicalMetadata = mockk(relaxed = true)
    private val matchUnlinkedManga: MatchUnlinkedManga = mockk(relaxed = true)
    private val trackChapter: TrackChapter = mockk(relaxed = true)
    private val trackPreferences: TrackPreferences = mockk(relaxed = true)
    private val trackerManager: TrackerManager = mockk(relaxed = true)
    private val refreshTracks: RefreshTracks = mockk(relaxed = true)

    private val interactor = MangaTrackInteractor(
        getTracks = getTracks,
        addTracks = addTracks,
        refreshCanonical = refreshCanonical,
        matchUnlinkedManga = matchUnlinkedManga,
        trackChapter = trackChapter,
        trackPreferences = trackPreferences,
        trackerManager = trackerManager,
        refreshTracks = refreshTracks,
    )

    /** Minimal 1.6 extension source: only a concrete [HttpSource] is a legal gateway delegate here. */
    private class FakeHttpSource : HttpSource() {
        override val baseUrl: String = "https://fake.source"
        override val name: String = "Fake Source"
        override val lang: String = "en"
        override val supportsLatest: Boolean = true

        override suspend fun getMangaUpdate(
            manga: SManga,
            chapters: List<SChapter>,
            fetchDetails: Boolean,
            fetchChapters: Boolean,
        ): SMangaUpdate = SMangaUpdate(manga, chapters)

        override suspend fun getPageList(chapter: SChapter): List<Page> = emptyList()
    }

    /** Explicit stub per the generic-typed relaxed-mock lesson: never let the wrapper be inferred. */
    private fun autoTrackPreference(value: AutoTrackState): Preference<AutoTrackState> {
        val preference = mockk<Preference<AutoTrackState>>()
        coEvery { preference.get() } returns value
        every { trackPreferences.autoUpdateTrackOnMarkRead() } returns preference
        return preference
    }

    @Test
    fun `bindEnhancedTrackers with a legacy source binds the trackers`() = runTest {
        val manga = Manga.create().copy(id = 1L)
        val source: SourceGateway = LegacySourceGateway(FakeHttpSource())

        interactor.bindEnhancedTrackers(manga, source)

        coVerify(exactly = 1) { addTracks.bindEnhancedTrackers(manga, source) }
    }

    @Test
    fun `bindEnhancedTrackers with a non-legacy gateway never binds`() = runTest {
        val manga = Manga.create().copy(id = 1L)
        val source: SourceGateway = mockk()

        interactor.bindEnhancedTrackers(manga, source)

        coVerify(exactly = 0) { addTracks.bindEnhancedTrackers(any(), any()) }
    }

    @Test
    fun `isAutoTrackStateAlways mirrors the preference value`() = runTest {
        autoTrackPreference(AutoTrackState.ALWAYS)

        assertTrue(interactor.isAutoTrackStateAlways())
        assertFalse(interactor.isAutoTrackStateNever())
    }

    @Test
    fun `isAutoTrackStateNever mirrors the preference value`() = runTest {
        autoTrackPreference(AutoTrackState.NEVER)

        assertFalse(interactor.isAutoTrackStateAlways())
        assertTrue(interactor.isAutoTrackStateNever())
    }

    @Test
    fun `trackChapter delegates the max chapter number`() = runTest {
        interactor.trackChapter(1L, 5.5)

        coVerify(exactly = 1) { trackChapter.await(1L, 5.5) }
    }

    @Test
    fun `getTracks and refreshTracks delegate to the track interactor surface`() = runTest {
        val tracks = listOf(
            Track(
                id = 1L,
                mangaId = 1L,
                trackerId = 2L,
                remoteId = 42L,
                libraryId = null,
                title = "AniList",
                lastChapterRead = 0.0,
                totalChapters = 10,
                status = 1,
                score = 0.0,
                remoteUrl = "https://track/42",
                startDate = 0L,
                finishDate = 0L,
                isPrivate = false,
            ),
        )
        coEvery { getTracks.await(1L) } returns tracks

        assertEquals(tracks, interactor.getTracks(1L))

        interactor.refreshTracks(1L)

        coVerify(exactly = 1) { refreshTracks.await(1L) }
    }

    @Test
    fun `matchUnlinkedManga returns the matcher's search key`() = runTest {
        val manga = Manga.create().copy(id = 1L, title = "Series")
        coEvery { matchUnlinkedManga.awaitSingle(manga) } returns "Series"

        assertEquals("Series", interactor.matchUnlinkedManga(manga))
    }
}
