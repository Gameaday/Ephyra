package ephyra.feature.manga.interactor

import ephyra.domain.category.interactor.SetMangaCategories
import ephyra.domain.jellyfin.interactor.SyncJellyfin
import ephyra.domain.manga.interactor.SetExcludedScanlators
import ephyra.domain.manga.interactor.UpdateManga
import ephyra.domain.manga.model.Manga
import ephyra.domain.manga.repository.MangaRepository
import ephyra.domain.track.interactor.AddTracks
import ephyra.domain.track.interactor.MatchUnlinkedManga
import ephyra.domain.track.interactor.RefreshCanonicalMetadata
import eu.kanade.tachiyomi.source.model.SManga
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MangaInfoInteractorTest {

    private val updateManga: UpdateManga = mockk(relaxed = true)
    private val mangaRepository: MangaRepository = mockk(relaxed = true)
    private val refreshCanonical: RefreshCanonicalMetadata = mockk(relaxed = true)
    private val matchUnlinkedManga: MatchUnlinkedManga = mockk(relaxed = true)
    private val syncJellyfin: SyncJellyfin = mockk(relaxed = true)
    private val setExcludedScanlators: SetExcludedScanlators = mockk(relaxed = true)
    private val setMangaCategories: SetMangaCategories = mockk(relaxed = true)
    private val addTracks: AddTracks = mockk(relaxed = true)

    private val interactor = MangaInfoInteractor(
        updateManga = updateManga,
        mangaRepository = mangaRepository,
        refreshCanonical = refreshCanonical,
        matchUnlinkedManga = matchUnlinkedManga,
        syncJellyfin = syncJellyfin,
        setExcludedScanlators = setExcludedScanlators,
        setMangaCategories = setMangaCategories,
        addTracks = addTracks,
    )

    private fun manga(id: Long = 1L, source: Long = 7L): Manga =
        Manga.create().copy(id = id, source = source, url = "/series/1")

    @Test
    fun `refreshFromAuthority with a canonical id refreshes canonical metadata`() = runTest {
        val linked = manga().copy(canonicalId = "al:21")

        interactor.refreshFromAuthority(linked)

        coVerify(exactly = 1) { refreshCanonical.await(linked) }
    }

    @Test
    fun `refreshFromAuthority without a canonical id never touches the authority`() = runTest {
        interactor.refreshFromAuthority(manga())

        coVerify(exactly = 0) { refreshCanonical.await(any()) }
    }

    @Test
    fun `updateFavorite returns the persistence result`() = runTest {
        coEvery { updateManga.awaitUpdateFavorite(1L, true) } returns true
        coEvery { updateManga.awaitUpdateFavorite(1L, false) } returns false

        assertTrue(interactor.updateFavorite(1L, true))
        assertEquals(false, interactor.updateFavorite(1L, false))
    }

    @Test
    fun `updateFetchInterval returns the persistence result`() = runTest {
        coEvery { updateManga.awaitUpdateFetchInterval(any(), any(), any()) } returns true

        assertTrue(interactor.updateFetchInterval(manga()))
    }

    @Test
    fun `pushMetadataToJellyfinIfLinked pushes the stored manga, not the caller's copy`() = runTest {
        val callerCopy = manga().copy(title = "Caller Title")
        val stored = manga().copy(title = "Stored Title")
        coEvery { mangaRepository.getMangaById(1L) } returns stored

        interactor.pushMetadataToJellyfinIfLinked(callerCopy)

        coVerify(exactly = 1) { syncJellyfin.pushMetadataToJellyfinIfLinked(stored) }
        coVerify(exactly = 0) { syncJellyfin.pushMetadataToJellyfinIfLinked(callerCopy) }
    }

    @Test
    fun `updateUpdateStrategy with a null network manga writes nothing`() = runTest {
        interactor.updateUpdateStrategy(manga(), networkManga = null, manualFetch = false)

        coVerify(exactly = 0) { updateManga.awaitUpdateFromSource(any(), any(), any()) }
    }

    @Test
    fun `updateUpdateStrategy maps the network manga onto the manga's source and persists`() = runTest {
        val local = manga(source = 7L)
        val network = SManga.create().apply {
            url = "/series/1"
            title = "Remote Title"
            author = "Remote Author"
        }

        interactor.updateUpdateStrategy(local, networkManga = network, manualFetch = true)

        coVerify(exactly = 1) {
            updateManga.awaitUpdateFromSource(
                local,
                match<Manga> { it.title == "Remote Title" && it.source == 7L },
                true,
            )
        }
    }

    @Test
    fun `excluded scanlators and categories delegate with the caller's values`() = runTest {
        interactor.setExcludedScanlators(1L, setOf("Group A"))
        interactor.setMangaCategories(1L, listOf(3L, 4L))

        coVerify(exactly = 1) { setExcludedScanlators.await(1L, setOf("Group A")) }
        coVerify(exactly = 1) { setMangaCategories.await(1L, listOf(3L, 4L)) }
    }
}
