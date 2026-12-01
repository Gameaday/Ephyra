package ephyra.app.architecture

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * UI modules receive [ephyra.source.api.SourceGateway] objects from the SourceManager since the
 * SourceGateway migration, so casts and identity checks against the legacy source vocabulary are
 * either a guaranteed ClassCastException (`as CatalogueSource` on a gateway) or dead code that
 * silently disables a feature (`is StubSource` can never be true for a gateway). Both have
 * shipped: the browse screen hard-cast a gateway and crashed every source browse, and the manga
 * screens' stub checks never fired.
 *
 * The sanctioned unwrapping path is the adapter set in
 * `presentation-core/.../util/system/SourceExtensions.kt` (`asHttpSource()`,
 * `asCatalogueSource()`, `asStubSource()`, ...). This gate fails when a UI module reaches
 * around it. Remove an entry only as part of an explicit compatibility migration.
 */
class SourceGatewayUiContractTest {

    /** Production sources of the modules that render gateway objects. */
    private val scannedRoots = listOf(
        "app/src/main/java/ephyra",
        "feature",
        "presentation-core/src/main",
        "presentation-widget/src/main",
    )

    /** Files whose job is the legacy unwrap itself. */
    private val allowedFiles = setOf(
        "presentation-core/src/main/java/ephyra/presentation/core/util/system/SourceExtensions.kt",
    )

    /**
     * Hard casts to, and identity checks against, the legacy source types, plus the
     * safe-cast forms. An `as? HttpSource` on a gateway is as dead as the hard cast but
     * reads like a null check, so instead of crashing it silently disables a feature:
     * the webview opened without the source's headers and the share-recommendation
     * dialog shipped without a url before the safe casts were banned. The initial gate
     * deliberately started with the crashing/never-true patterns; the safe-cast forms
     * joined in the same-day sweep that found the last two live sites.
     */
    private val forbiddenPatterns = listOf(
        Regex("""\bas\s+HttpSource\b"""),
        Regex("""\bas\s+CatalogueSource\b"""),
        Regex("""\bas\s+LocalSource\b"""),
        Regex("""\bas\s+StubSource\b"""),
        Regex("""\bas\s+ResolvableSource\b"""),
        Regex("""\bas\s+ConfigurableSource\b"""),
        Regex("""\bas\s+UnmeteredSource\b"""),
        Regex("""\bas\s+Source\b"""),
        Regex("""[!\s]is\s+StubSource\b"""),
        // Safe casts are as dead as the hard casts above: on a gateway `as? HttpSource`
        // is always null, so the guarded block silently never runs.
        Regex(
            """\bas\?\s+(?:HttpSource|CatalogueSource|LocalSource|StubSource|ResolvableSource|ConfigurableSource|UnmeteredSource|Source)\b""",
        ),
    )

    @Test
    fun `ui modules do not cast or identity-check gateways against legacy source types`() {
        val root = repositoryRoot()
        val scannedFiles = scannedRoots
            .map { File(root, it) }
            .flatMap { base ->
                require(base.exists()) { "Scanned root missing: " + base.absolutePath }
                base.walkTopDown()
                    .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
                    .toList()
            }
            .filter { file -> file.relativeTo(root).invariantSeparatorsPath !in allowedFiles }

        assertTrue(scannedFiles.isNotEmpty(), "No UI source files found to scan")

        val violations = scannedFiles.flatMap { file ->
            val text = stripComments(file.readText())
            forbiddenPatterns
                .filter { pattern -> pattern.containsMatchIn(text) }
                .map { pattern ->
                    file.relativeTo(root).invariantSeparatorsPath + " matches " + pattern.pattern
                }
        }

        assertTrue(
            violations.isEmpty(),
            "UI modules must unwrap SourceGateway values through the presentation-core adapters " +
                "instead of casting to or checking against legacy source types:\n" +
                violations.joinToString("\n"),
        )
    }

    /**
     * Comments document migrations and routinely name the legacy types, so they are stripped
     * before the token scan. Only line and block comments are removed; string literals are not
     * stripped, which is fine for a gate that errs toward failing loudly.
     */
    private fun stripComments(text: String): String {
        val withoutBlock = text.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        return withoutBlock
            .lineSequence()
            .map { line -> line.replace(Regex("//.*$"), "") }
            .joinToString("\n")
    }

    private fun repositoryRoot(): File {
        var directory: File? = File(".").absoluteFile
        while (directory != null && !File(directory, "settings.gradle.kts").exists()) {
            directory = directory.parentFile
        }
        return requireNotNull(directory) { "Could not locate repository root" }
    }
}
