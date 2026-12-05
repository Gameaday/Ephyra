package ephyra.app.architecture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Ratchets the extension-ABI quarantine in `core:domain` (ROADMAP.md, "Architecture quarantine").
 *
 * The domain must not import the source ABI, `eu.kanade.tachiyomi.source.*`. Twelve files still
 * do, because they are the legacy compatibility surface whose product migration the owner
 * deferred by decision (ledger B6, 2026-11-08: the extension fleet is the content carrier).
 * This gate freezes that set: a NEW source-ABI import anywhere in domain fails the build, and
 * migrating a declared file forces its removal here, so the list can only shrink.
 *
 * Scope note: `eu.kanade.tachiyomi.network` is NOT the source ABI. That package is the fork's
 * own network layer, implemented in `core:common` (NetworkHelper, GET, awaitSuccess, parseAs,
 * HttpException) and kept under the legacy name because extensions compile against it. The
 * domain importing it is infrastructure use, not an ABI leak, so the forbidden pattern is
 * `eu.kanade.tachiyomi.source` specifically.
 *
 * It is deliberately a ratchet, not a ban: a repo-wide ban would fail on day one and become an
 * inert red gate (the B-050 failure mode). Widen it as the deferred migration lands.
 */
class DomainLegacyImportGateTest {

    @Test
    fun `no domain file outside the declared set imports the source ABI`() {
        val offenders = domainFiles()
            .filter { file -> file.relativeTo(root).invariantSeparatorsPath !in DECLARED_DOMAIN_LEGACY_FILES }
            .filter { file -> file.readText().contains("import eu.kanade.tachiyomi.source") }
            .map { it.relativeTo(root).invariantSeparatorsPath }

        assertTrue(
            offenders.isEmpty(),
            "New legacy source-ABI import in core:domain. The quarantine (ROADMAP.md) allows " +
                "eu.kanade.tachiyomi.source only inside the declared compatibility files; replace " +
                "the type in the domain API instead, or move the conversion into :source-bridge:\n" +
                offenders.joinToString("\n") { "  $it" },
        )
    }

    @Test
    fun `declarations have not gone stale`() {
        val present = domainFiles()
            .filter { file -> file.readText().contains("import eu.kanade.tachiyomi.source") }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .toSet()
        val stale = DECLARED_DOMAIN_LEGACY_FILES - present

        assertTrue(
            stale.isEmpty(),
            "DECLARED_DOMAIN_LEGACY_FILES still lists $stale, which no longer imports the ABI. " +
                "Remove the declaration so the ratchet tightens as the migration lands.",
        )
    }

    @Test
    fun `the gate is inspecting real files, not an empty list`() {
        val files = domainFiles()
        assertTrue(files.isNotEmpty(), "core/domain yielded no Kotlin files; vacuous pass")
        assertTrue(
            files.any { it.relativeTo(root).invariantSeparatorsPath in DECLARED_DOMAIN_LEGACY_FILES },
            "None of the declared legacy files were found; the scan path is wrong",
        )
    }

    private fun domainFiles(): List<File> =
        File(root, "core/domain/src/main").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    private val root: File by lazy {
        var directory: File? = File(".").absoluteFile
        while (directory != null && !File(directory, "settings.gradle.kts").exists()) {
            directory = directory.parentFile
        }
        requireNotNull(directory) { "Could not locate repository root" }
    }

    private companion object {
        /** The twelve files the quarantine has not yet reached; each names why it remains. */
        val DECLARED_DOMAIN_LEGACY_FILES = setOf(
            // Page: the mutable Android-coupled DTO still carried by the download path (ROADMAP's
            // highest-value target; replacement is the sealed domain ContentPage).
            "core/domain/src/main/java/ephyra/domain/download/model/Download.kt",
            "core/domain/src/main/java/ephyra/domain/download/service/DownloadManager.kt",
            // Source family: the extension/tracker/registry surface that consumes the legacy fleet.
            "core/domain/src/main/java/ephyra/domain/extension/interactor/GetExtensionSources.kt",
            "core/domain/src/main/java/ephyra/domain/extension/model/Extension.kt",
            "core/domain/src/main/java/ephyra/domain/manga/interactor/UnifiedSearchEngine.kt",
            "core/domain/src/main/java/ephyra/domain/source/model/SourceExtensions.kt",
            "core/domain/src/main/java/ephyra/domain/source/model/SourceFilter.kt",
            "core/domain/src/main/java/ephyra/domain/source/model/StubSource.kt",
            "core/domain/src/main/java/ephyra/domain/source/registry/SourceRegistry.kt",
            "core/domain/src/main/java/ephyra/domain/track/interactor/AddTracks.kt",
            "core/domain/src/main/java/ephyra/domain/track/service/EnhancedTracker.kt",
            // SManga inbound bridge for the deferred legacy search path (moves with UnifiedSearchEngine).
            "core/domain/src/main/java/ephyra/domain/manga/model/SManga.kt",
        )
    }
}
