package ephyra.app.architecture

import java.io.File
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * The series page's WebView action ("visit the origin") renders only when the screen decides the
 * source is online. That decision used a legacy-type identity check on the gateway-typed state,
 * which is always false, so the action silently disappeared from every series page (owner report
 * 2026-12-01). This gate pins the decision to the unwrap adapter. Scanned on the single screen
 * because the rule is about this screen's decision: the repo-wide gateway ban lives in
 * `SourceGatewayUiContractTest`, which cannot ban the `is`-check family outright because files
 * that operate on real legacy objects (the extension-installed source list, the already-unwrapped
 * reader source) check those types legitimately.
 */
class MangaScreenWebViewOriginGateTest {

    private fun codeOf(relativePath: String): String {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relativePath)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile
        }
        throw AssertionError("$relativePath not found from ${File(".").absolutePath}")
    }

    @Test
    fun `the series page decides online source through the unwrap, never a gateway identity check`() {
        val code = codeOf("feature/manga/src/main/kotlin/ephyra/feature/manga/MangaScreen.kt")
        assertFalse(
            Regex("""\.source\s+is\s+HttpSource""").containsMatchIn(code),
            "successState.source is a SourceGateway; an identity check against HttpSource on it " +
                "is always false and silently removes the WebView action. Decide through the " +
                "asHttpSource() unwrap instead.",
        )
        assertTrue(
            code.contains("successState.source.asHttpSource() != null"),
            "the online-source decision must come from the presentation-core unwrap adapter.",
        )
    }
}
