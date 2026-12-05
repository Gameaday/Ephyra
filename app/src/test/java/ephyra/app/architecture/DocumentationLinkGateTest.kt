package ephyra.app.architecture

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The documentation link/index gate GOV-003 and DOC-001 cite (ledger rows).
 *
 * Every relative markdown link in the current doc set must resolve. The 2026-11 documentation cut
 * deleted seventeen links' targets and nothing caught it; this is the gate that would have.
 *
 * Scope: `doc/**/*.md` plus the root `README.md` and `ROADMAP.md`. `CHANGELOG.md` is excluded
 * deliberately: it is the historical record of shipped releases and its references to removed
 * documents are history, not navigation (the same reason ADRs are never edited in place).
 */
class DocumentationLinkGateTest {

    @Test
    fun `every relative markdown link in the current doc set resolves`() {
        val offenders = scannedFiles().flatMap { file -> danglingLinks(file) }

        assertTrue(
            offenders.isEmpty(),
            "Dangling documentation links (the doc set was cut on 2026-11; fix or remove each):\n" +
                offenders.joinToString("\n") { "  $it" },
        )
    }

    @Test
    fun `the gate is inspecting real files, not an empty list`() {
        val files = scannedFiles()
        assertTrue(files.size >= 40, "Only ${files.size} doc files scanned; the path is wrong")
        val links = files.sumOf { file -> relativeLinks(file).size }
        assertTrue(links >= 100, "Only $links relative links scanned; the parser is wrong")
    }

    private fun scannedFiles(): List<File> {
        val root = repositoryRoot()
        val docFiles = File(root, "doc").walkTopDown().filter { it.isFile && it.extension == "md" }
        val rootDocs = listOf("README.md", "ROADMAP.md").map { File(root, it) }
        return (docFiles + rootDocs).toList()
    }

    private fun danglingLinks(file: File): List<String> =
        relativeLinks(file).filterNot { target ->
            val resolved = File(file.parentFile, target.substringBefore('#'))
            resolved.exists()
        }.map { "${file.relativeTo(repositoryRoot()).invariantSeparatorsPath} -> $it" }

    private fun relativeLinks(file: File): List<String> =
        LINK.findAll(file.readText())
            .map { it.groupValues[1] }
            .filter { target ->
                !target.startsWith("http://") &&
                    !target.startsWith("https://") &&
                    !target.startsWith("mailto:") &&
                    !target.startsWith("#") &&
                    target.isNotBlank()
            }
            .toList()

    private fun repositoryRoot(): File {
        var directory: File? = File(".").absoluteFile
        while (directory != null && !File(directory, "settings.gradle.kts").exists()) {
            directory = directory.parentFile
        }
        return requireNotNull(directory) { "Could not locate repository root" }
    }

    private companion object {
        val LINK = Regex("""\[[^\]]*\]\(([^)]+)\)""")
    }
}
