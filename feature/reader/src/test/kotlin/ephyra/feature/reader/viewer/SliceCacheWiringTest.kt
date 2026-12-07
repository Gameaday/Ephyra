package ephyra.feature.reader.viewer

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The decoded-slice cache must be **wired end to end**, not merely available.
 *
 * `MED-002`/`MED-004`'s open "decode/cache integration" was the absence of a cross-composition
 * slice cache: `PagePixelSurface` decoded into `produceState`, so a page's slices died with its
 * LazyColumn item and were re-decoded on every revisit. The cache is only real if four things hold,
 * and each is asserted here because a behavioural test cannot see a cache that is never consulted
 * (the same limit `ViewportPinWiringTest` states for the pin):
 *
 *  1. `PagePixelSurface` reads and writes the cache (cache-aside).
 *  2. `ReaderChapter` owns a chapter-scoped cache and releases it on disposal.
 *  3. `ChapterLoader` constructs one per chapter.
 *  4. Both render hosts pass the chapter's cache in.
 *
 * Falsification: deleting any one of these turns this red — the gate is only trustworthy because it
 * has been seen to fail when the wiring is removed, not only seen green.
 */
class SliceCacheWiringTest {

    private fun sourceOf(relativePath: String): String {
        val file = locate(relativePath)
        assertTrue("$relativePath not found (searched from ${file.parentFile})", file.exists())
        return file.readText()
    }

    private fun locate(relativePath: String): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relativePath)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        return File(".", relativePath).absoluteFile
    }

    @Test
    fun `PagePixelSurface consults the cache on read and retains on write`() {
        val source = sourceOf("feature/reader/src/main/kotlin/ephyra/feature/reader/viewer/render/PagePixelSurface.kt")
        assertTrue(
            "PagePixelSurface must read through the cache (cache-aside).",
            source.contains("sliceCache?.get("),
        )
        assertTrue(
            "PagePixelSurface must retain the decoded set for the next composition.",
            source.contains("sliceCache.put("),
        )
    }

    @Test
    fun `ReaderChapter owns and releases a chapter-scoped slice cache`() {
        val source = sourceOf("feature/reader/src/main/kotlin/ephyra/feature/reader/model/ReaderChapter.kt")
        assertTrue("ReaderChapter must own a sliceCache field.", source.contains("var sliceCache:"))
        assertTrue("ReaderChapter must expose releaseSliceCache().", source.contains("fun releaseSliceCache("))

        val unref = functionBody(source, "fun unref(")
        assertTrue(
            "unref must release the slice cache before the page list drops.",
            unref.contains("releaseSliceCache()"),
        )
    }

    @Test
    fun `ChapterLoader constructs a slice cache per chapter`() {
        val source = sourceOf("feature/reader/src/main/kotlin/ephyra/feature/reader/loader/ChapterLoader.kt")
        assertTrue(
            "ChapterLoader must construct a BitmapSliceCache for each chapter.",
            source.contains("BitmapSliceCache("),
        )
    }

    @Test
    fun `both render hosts pass the chapter slice cache`() {
        val pager = sourceOf("feature/reader/src/main/kotlin/ephyra/feature/reader/viewer/pager/ZoomableMangaPage.kt")
        val webtoon =
            sourceOf("feature/reader/src/main/kotlin/ephyra/feature/reader/viewer/webtoon/ComposeWebtoonReader.kt")
        assertTrue("ZoomableMangaPage must pass sliceCache.", pager.contains("sliceCache = page.chapter.sliceCache"))
        assertTrue(
            "ComposeWebtoonReader must pass sliceCache.",
            webtoon.contains("sliceCache = page.chapter.sliceCache"),
        )
    }

    /** Brace-matched body extraction, so the unref assertion covers the whole function. */
    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("no declaration of `$signature`", start >= 0)
        val open = source.indexOf('{', start)
        assertTrue("`$signature` has no body", open >= 0)
        var depth = 0
        var i = open
        while (i < source.length) {
            when (source[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return source.substring(open, i + 1)
                }
            }
            i++
        }
        return ""
    }
}
