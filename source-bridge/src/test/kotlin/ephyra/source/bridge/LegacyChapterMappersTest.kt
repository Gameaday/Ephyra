package ephyra.source.bridge

import ephyra.domain.chapter.model.Chapter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LegacyChapterMappersTest {

    @Test
    fun `a chapter converts to the legacy model`() {
        val chapter = Chapter.create().copy(
            url = "/a/1",
            name = "Ch 1",
            dateUpload = 123L,
            chapterNumber = 12.5,
            scanlator = "S",
        )

        val legacy = chapter.toSChapter()

        assertEquals("/a/1", legacy.url)
        assertEquals("Ch 1", legacy.name)
        assertEquals(123L, legacy.date_upload)
        assertEquals(12.5f, legacy.chapter_number)
        assertEquals("S", legacy.scanlator)
    }
}
