package eu.kanade.tachiyomi.source.model

import eu.kanade.tachiyomi.AppInfo
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant

/**
 * Contract tests for the `tachiyomix 1.7` extension model surface.
 *
 * Extensions compiled against `tachiyomix 1.7` dynamically link against these properties, enums,
 * and constructors at runtime. Catching mismatches here prevents mid-browse `NoSuchFieldError`,
 * `NoSuchMethodError`, and non-null `NullPointerException` failures.
 */
class ExtensionModelCompatibilityTest {

    @Suppress("DEPRECATION")
    @Test
    fun `a 1_7 extension can assign all manga fields upstream declares`() {
        val manga = SManga.create().apply {
            genres = listOf("Action", "Fantasy")
            banner = "https://cdn.example.com/banner.jpg"
            altTitles = listOf("Official Name")
            language = "ja"
            originalLanguage = "ja"
            rating = SManga.Rating(score = 87, votes = 1234)
            externalLinks = listOf(SManga.ExternalLink("Official", "https://example.com", "ja"))
            extraInfo = listOf(SManga.ExtraInfo("Publisher", "Example"))
            trackers = mapOf(SManga.Tracker.AniList to "42")
            stats = SManga.Stats(views = 1000L, likes = 200L, followers = 50L)
            readingMode = SManga.ReadingMode.RightToLeft
            contentRating = SManga.ContentRating.Adults
            status = SManga.UPCOMING
        }

        assertEquals(listOf("Action", "Fantasy"), manga.genres)
        assertEquals("Action, Fantasy", manga.genre)
        assertEquals("https://cdn.example.com/banner.jpg", manga.banner)
        assertEquals(listOf("Official Name"), manga.altTitles)
        assertEquals("ja", manga.language)
        assertEquals("ja", manga.originalLanguage)
        assertEquals(87, manga.rating?.score)
        assertEquals(1234, manga.rating?.votes)
        assertEquals(87, manga.score)
        assertEquals(1, manga.externalLinks.size)
        assertEquals(1, manga.extraInfo.size)
        assertEquals("42", manga.trackers[SManga.Tracker.AniList])
        assertEquals(SManga.Stats(1000L, 200L, 50L), manga.stats)
        assertEquals(SManga.ReadingMode.RightToLeft, manga.readingMode)
        assertEquals(SManga.ContentRating.Adults, manga.contentRating)
        assertEquals(8, manga.status)
        assertEquals(7, SManga.DROPPED)
    }

    @Test
    fun `content rating is nullable and accepts null without throwing`() {
        val manga = SManga.create()
        assertNull(manga.contentRating)

        manga.contentRating = SManga.ContentRating.Everyone
        assertEquals(SManga.ContentRating.Everyone, manga.contentRating)

        // This is the exact call that throws NullPointerException on a non-null setter.
        manga.contentRating = null
        assertNull(manga.contentRating)
    }

    @Test
    fun `content rating enum matches upstream tachiyomix 1_7 values`() {
        assertEquals(
            listOf("Everyone", "Teen", "Mature", "Adults"),
            SManga.ContentRating.entries.map { it.name },
        )
    }

    @Test
    fun `reading mode enum matches upstream tachiyomix 1_7 PascalCase values`() {
        assertEquals(
            listOf("RightToLeft", "LeftToRight", "LongStrip"),
            SManga.ReadingMode.entries.map { it.name },
        )
    }

    @Suppress("DEPRECATION")
    @Test
    fun `a 1_7 extension can assign all chapter fields upstream declares`() {
        val unlockAt = Instant.fromEpochSeconds(1_800_000_000L)
        val chapter = SChapter.create().apply {
            thumbnail = SChapter.Thumbnail("https://cdn.example.com/ch1.jpg", aspectRatio = 1.5)
            number = "12.5a"
            volume = "3"
            scanlators = listOf("Group A")
            language = "en"
            contentAccess = SChapter.ContentAccess.Scheduled(unlockAt)
            note = "Available Friday"
            stats = SChapter.Stats(views = 500L, likes = 42L)
            hasMusic = true
        }

        assertEquals("https://cdn.example.com/ch1.jpg", chapter.thumbnail?.url)
        assertEquals(1.5, chapter.thumbnail?.aspectRatio)
        assertEquals("12.5a", chapter.number)
        assertEquals("3", chapter.volume)
        assertEquals(listOf("Group A"), chapter.scanlators)
        assertEquals("Group A", chapter.scanlator)
        assertEquals("en", chapter.language)
        assertEquals(SChapter.ContentAccess.Scheduled(unlockAt), chapter.contentAccess)
        assertTrue(chapter.locked)
        assertEquals("Available Friday", chapter.note)
        assertEquals(SChapter.Stats(500L, 42L), chapter.stats)
        assertTrue(chapter.hasMusic)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `genres and genre mirror each other on SMangaImpl`() {
        val modern = SManga.create().apply { genres = listOf("Action", "Fantasy") }
        assertEquals(listOf("Action", "Fantasy"), modern.effectiveGenres())
        assertEquals("Action, Fantasy", modern.genre)

        val legacy = SManga.create().apply { genre = "Action, Fantasy" }
        assertEquals(listOf("Action", "Fantasy"), legacy.genres)
        assertEquals(listOf("Action", "Fantasy"), legacy.effectiveGenres())
    }

    @Suppress("DEPRECATION")
    @Test
    fun `number and chapter_number mirror each other and treat nan as absent`() {
        val chapter = SChapter.create().apply { number = "12.5a" }
        assertEquals("12.5a", chapter.effectiveNumber())

        val legacy = SChapter.create().apply { chapter_number = 12.5f }
        assertEquals("12.5", legacy.number)
        assertEquals("12.5", legacy.effectiveNumber())

        chapter.number = "nan"
        assertNull(chapter.effectiveNumber())
        assertEquals(-1f, chapter.chapter_number)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `an unset chapter defaults match expected values`() {
        val chapter = SChapter.create()
        assertNull(chapter.effectiveNumber())
        assertNull(chapter.number)
        assertEquals(SChapter.ContentAccess.Open, chapter.contentAccess)
        assertFalse(chapter.locked)
        assertFalse(chapter.hasMusic)
    }

    @Test
    fun `copy carries every field including the 1_7 ones`() {
        val original = SManga.create().apply {
            url = "/manga/1"
            title = "Title"
            genres = listOf("Action")
            altTitles = listOf("Alt")
            banner = "https://cdn.example.com/b.jpg"
            language = "en"
            originalLanguage = "ja"
            rating = SManga.Rating(score = 42, votes = 100)
            externalLinks = listOf(SManga.ExternalLink("Site", "https://example.com"))
            extraInfo = listOf(SManga.ExtraInfo("Year", "2026"))
            trackers = mapOf(SManga.Tracker.MyAnimeList to "99")
            stats = SManga.Stats(views = 10L, likes = 2L, followers = 3L)
            contentRating = SManga.ContentRating.Mature
            readingMode = SManga.ReadingMode.LongStrip
        }
        val copy = original.copy()
        assertEquals(original.genres, copy.genres)
        assertEquals(original.altTitles, copy.altTitles)
        assertEquals(original.banner, copy.banner)
        assertEquals(original.language, copy.language)
        assertEquals(original.originalLanguage, copy.originalLanguage)
        assertEquals(original.rating?.score, copy.rating?.score)
        assertEquals(original.rating?.votes, copy.rating?.votes)
        assertEquals(original.externalLinks.size, copy.externalLinks.size)
        assertEquals(original.extraInfo.size, copy.extraInfo.size)
        assertEquals(original.trackers, copy.trackers)
        assertEquals(original.stats, copy.stats)
        assertEquals(original.contentRating, copy.contentRating)
        assertEquals(original.readingMode, copy.readingMode)
    }

    @Test
    fun `SChapter copyFrom carries every 1_7 field`() {
        val unlockAt = Instant.fromEpochSeconds(1_800_000_000L)
        val source = SChapter.create().apply {
            url = "/ch/1"
            name = "Ch 1"
            thumbnail = SChapter.Thumbnail("https://cdn.example.com/t.jpg", 0.75)
            volume = "1"
            number = "1a"
            scanlators = listOf("Team A")
            language = "en"
            contentAccess = SChapter.ContentAccess.Scheduled(unlockAt)
            note = "Soon"
            stats = SChapter.Stats(views = 77L, likes = 8L)
            hasMusic = true
        }
        val target = SChapter.create().apply { copyFrom(source) }
        assertEquals(source.thumbnail?.url, target.thumbnail?.url)
        assertEquals(source.volume, target.volume)
        assertEquals(source.number, target.number)
        assertEquals(source.scanlators, target.scanlators)
        assertEquals(source.language, target.language)
        assertEquals(source.contentAccess, target.contentAccess)
        assertEquals(source.note, target.note)
        assertEquals(source.stats, target.stats)
        assertEquals(source.hasMusic, target.hasMusic)
    }

    @Test
    fun `Page supports 1_7 constructors and musicKey`() {
        val empty = Page()
        assertEquals("", empty.url)
        assertNull(empty.imageUrl)
        assertNull(empty.musicKey)

        val modern =
            Page(url = "https://example.com/p1", imageUrl = "https://cdn.example.com/1.jpg", musicKey = "bgm-1")
        assertEquals("https://example.com/p1", modern.url)
        assertEquals("https://cdn.example.com/1.jpg", modern.imageUrl)
        assertEquals("bgm-1", modern.musicKey)
    }

    @Test
    fun `Source language normalizes legacy lang values`() {
        fun sourceWith(langValue: String): Source = object : Source {
            override val id: Long = 1L
            override val name: String = "Test"
            override val lang: String = langValue
            override suspend fun getPageList(chapter: SChapter): List<Page> = emptyList()
        }
        assertEquals("mul", sourceWith("all").language)
        assertEquals("und", sourceWith("other").language)
        assertEquals("und", sourceWith("").language)
        assertEquals("ja", sourceWith("ja").language)
    }

    @Test
    fun `AppInfo exposes getMaxContentRating`() {
        val previous = AppInfo.getMaxContentRating()
        try {
            AppInfo.setMaxContentRating(SManga.ContentRating.Teen)
            assertEquals(SManga.ContentRating.Teen, AppInfo.getMaxContentRating())
        } finally {
            AppInfo.setMaxContentRating(previous)
        }
    }

    @Test
    fun `SMangaUpdate supports related callback and eager constructor`() = runBlocking {
        val manga = SManga.create().apply { url = "/manga/1" }
        val related = SManga.create().apply { url = "/manga/2" }
        val update = SMangaUpdate(manga, listOf(SChapter.create()), listOf(related))
        assertEquals(manga, update.manga())
        assertEquals(1, update.chapters().size)
        assertEquals(listOf(related), update.related?.invoke())
    }

    @Test
    fun `a deferred chapters fetch does not run until it is awaited`() = runBlocking {
        var fetched = false
        val manga = SManga.create().apply { url = "/manga/1" }
        val update = SMangaUpdate(
            manga,
            chapters = {
                fetched = true
                listOf(SChapter.create())
            },
        )

        assertFalse(fetched, "constructing the update must not perform the chapter fetch")
        assertEquals(manga, update.manga())

        assertFalse(fetched, "reading only the manga must not perform the chapter fetch")
        update.chapters()
        assertTrue(fetched, "awaiting the chapters must run the fetch")
    }

    @Test
    fun `an entirely deferred update resolves both parts on await`() = runBlocking {
        val manga = SManga.create().apply { url = "/manga/1" }
        val update = SMangaUpdate({ manga }, { listOf(SChapter.create()) })
        assertEquals(manga, update.manga())
        assertEquals(1, update.chapters().size)
        assertNull(update.related)
    }

    @Test
    fun `the legacy blocking accessors exist under the names compiled extensions call`() {
        listOf(
            "getManga" to SManga::class.java,
            "getChapters" to List::class.java,
        ).forEach { (name, returnType) ->
            val method = declaredLegacy(name, returnType)
            assertNotNull(
                method,
                "SMangaUpdate is missing `$name() : ${returnType.simpleName}`, which compiled " +
                    "extensions call.",
            )
            assertEquals(0, method!!.parameterCount)
        }
    }

    private fun declaredLegacy(name: String, returnType: Class<*>): java.lang.reflect.Method? =
        SMangaUpdate::class.java.declaredMethods
            .firstOrNull { it.name == name && it.returnType == returnType }
            ?.apply { isAccessible = true }

    @Test
    fun `the legacy accessor returns the value rather than throwing`() {
        val manga = SManga.create().apply { url = "/manga/1" }
        val update = SMangaUpdate(manga, listOf(SChapter.create()))
        assertEquals(manga, invokeLegacy(update, "getManga"))
        assertEquals(1, (invokeLegacy(update, "getChapters") as List<*>).size)
    }

    @Test
    fun `the legacy accessor resolves a deferred update too`() {
        val manga = SManga.create().apply { url = "/manga/1" }
        val update = SMangaUpdate(manga, chapters = { listOf(SChapter.create()) })
        assertEquals(manga, invokeLegacy(update, "getManga"))
        assertEquals(1, (invokeLegacy(update, "getChapters") as List<*>).size)
    }

    private fun invokeLegacy(target: SMangaUpdate, method: String): Any? =
        SMangaUpdate::class.java.declaredMethods
            .first { it.name == method && !it.returnType.name.startsWith("kotlin.jvm.functions") }
            .apply { isAccessible = true }
            .invoke(target)
}
