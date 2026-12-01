package ephyra.app.architecture

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The library-update notification's Cancel action routes to `LibraryUpdateJob.stop`. That stop
 * once called `cancelUniqueWork(TAG)`, but both enqueue sites use UNIQUE work names
 * (`LibraryUpdate-auto`, `LibraryUpdate-manual`) and `TAG` is only a tag, so the call matched
 * nothing: the Cancel action was a silent no-op and the ongoing progress notification could not
 * be dismissed while the update ran (owner report, 2026-12-01). The gate pins the fix — a tag
 * query for RUNNING work cancelled by id, the pattern `MetadataUpdateJob.stop` already uses —
 * so the never-enqueued-name call cannot come back.
 */
class LibraryUpdateStopContractTest {

    /** Resolves the source relative to the repo root, whichever module directory is the CWD. */
    private fun jobCode(): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "app/src/main/java/ephyra/app/data/library/LibraryUpdateJob.kt")
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile
        }
        throw AssertionError("LibraryUpdateJob.kt not found from ${File(".").absolutePath}")
    }

    @Test
    fun `stop cancels running update work by id, not a never-enqueued unique name`() {
        val code = jobCode()
        assertTrue(
            code.contains("fromTags(listOf(TAG))") && code.contains("cancelWorkById"),
            "LibraryUpdateJob.stop must find RUNNING work via the shared TAG and cancel it by id; " +
                "the Cancel action on the progress notification routes here, and a call that " +
                "matches nothing strands the ongoing notification.",
        )
        assertTrue(
            !Regex("cancelUniqueWork\\s*\\(\\s*TAG\\s*\\)").containsMatchIn(code),
            "stop must not call cancelUniqueWork(TAG): TAG is a tag, not a unique work name — " +
                "the call matches nothing and the Cancel action does nothing.",
        )
    }
}
