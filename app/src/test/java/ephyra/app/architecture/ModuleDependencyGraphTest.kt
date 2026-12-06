package ephyra.app.architecture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Lists the files git tracks in this repository, as absolute [File]s.
 *
 * Repository-walking gates used to be built on `File.walkTopDown()` plus a hand-maintained list of
 * directories to exclude (`build/`, `.git/`, and an agent worktree directory). That list is a
 * correctness liability: a gate that must be told about every directory that can appear inside the
 * repository will eventually miss one, and it fails *open* — the unseen tree is simply not checked.
 * `SigningSecretTest` is the sharp case, because a keystore hidden in an unscanned tree is exactly
 * the leak it exists to catch.
 *
 * `git ls-files` cannot see untracked or ignored trees at all, so a stale worktree, a build output
 * directory, or a stray clone is excluded structurally rather than by a rule someone has to
 * remember. The cost is that the gate reads the *index*, which is the right thing to check: the
 * question these gates answer is "what is this repository committing", not "what exists on this
 * disk".
 *
 * **Failure behaviour is fail-open and is stated rather than hidden.** If git cannot be executed,
 * `list` returns empty, and both consumers assert "nothing offending was found" — so the gate passes
 * without having checked anything. That is the correct trade for a repository-shape gate, whose
 * real risk is noise from a 1200-file project, but it is a real limitation: on a machine with no git
 * on `PATH`, these two gates are inert. The mitigation is that the environment which runs them
 * (CI and every developer checkout) necessarily has git, so the case does not arise in practice. A
 * future change that makes a gate load-bearing for security should assert the file list is
 * non-empty rather than rely on this.
 */
object TrackedFiles {
    fun list(root: File): List<File> {
        val process =
            ProcessBuilder("git", "-C", root.absolutePath, "ls-files", "-z")
                .redirectErrorStream(false)
                .start()
        val stdout = process.inputStream.bufferedReader().use { it.readText() }
        val exit = process.waitFor()
        if (exit != 0) return emptyList()
        return stdout
            .split('\u0000')
            .filter { it.isNotBlank() }
            .map { File(root, it) }
    }
}

/**
 * ARC-001 — enforce the target module dependency graph.
 *
 * The repository's confirmed debt (ledger row B-006) is that `presentation-core` exports
 * `core:data`, and that feature modules broadly depend on data. A cap on the raw number of
 * `projects.*` edges would only say that a total cannot grow unseen; it cannot say *which* edges are
 * wrong. A graph rule can, and it is the rule that eventually lets B-006 be closed rather than
 * merely counted.
 *
 * The rules encoded here are the structural ones that hold for a layered Android project and that
 * the reconstruction is moving toward. They are deliberately about graph shape, not about specific
 * modules, so that retiring a legacy edge satisfies the rule automatically instead of needing the
 * test rewritten. That is the deliberate difference between a gate and a metric: these rules do not
 * move when a number moves, and they cannot be satisfied by editing one.
 *
 * E2 by construction — parses the build scripts from disk; no device required.
 */
class ModuleDependencyGraphTest {

    @Test
    fun `core domain has no unacknowledged project dependencies`() {
        val edges = edgesFrom("core/domain")
        val undeclared = edges - DECLARED_CORE_DOMAIN_EDGES
        assertTrue(
            undeclared.isEmpty(),
            "core:domain is the pure contract layer and must depend on no other project " +
                "(ADR-0001: one owner per truth, and a pure core cannot be owned by an impure " +
                "module). These edges are not declared in DECLARED_CORE_DOMAIN_EDGES: $undeclared. " +
                "Either remove the dependency or declare it with a removal condition, the same way " +
                "SEC-003 requires of a manifest permission.",
        )
    }

    @Test
    fun `core domain declarations have not gone stale`() {
        val stale = DECLARED_CORE_DOMAIN_EDGES - edgesFrom("core/domain")
        assertTrue(
            stale.isEmpty(),
            "DECLARED_CORE_DOMAIN_EDGES still lists $stale, which no longer exists. Remove the " +
                "declaration so the exception list reflects reality — and treat removing the edge " +
                "as the prompt to tighten the layer.",
        )
    }

    @Test
    fun `core modules do not depend on feature modules`() {
        val offenders = allEdges()
            .filter { isLayer(it.from, "core", "source", "presentation") }
            .filter { isLayer(it.to, "feature") }
        assertTrue(
            offenders.isEmpty(),
            "A dependency from a core/presentation/source module into a feature module inverts the " +
                "layering. Offenders: $offenders",
        )
    }

    @Test
    fun `feature modules do not depend on each other`() {
        val offenders = allEdges()
            .filter { isLayer(it.from, "feature") && isLayer(it.to, "feature") }
            .filterNot { it in designSystemEdges }
            .filterNot { it in DECLARED_FEATURE_EDGES }
        assertTrue(
            offenders.isEmpty(),
            "Feature-to-feature edges let one product slice reach into another's internals and " +
                "makes features impossible to delete independently. These are not declared in " +
                "DECLARED_FEATURE_EDGES (or exempt as design-system edges): $offenders. " +
                "Feature-to-feature dependencies are the confirmed debt in ledger row B-006; a new " +
                "one must be routed through a public navigation contract instead of a direct module " +
                "edge.",
        )
    }

    @Test
    fun `a design-system module cannot become a product slice by accident`() {
        // The exemption above is only honest if a design-system module *cannot* hold product logic.
        // A ViewModel or a Hilt module would make it a product slice with extra steps, at which point
        // treating its inbound edges as healthy would be exactly the false negative B-006 warns about.
        val offenders = DESIGN_SYSTEM_MODULES
            .map { module -> module to sourceFiles(module) }
            .flatMap { (module, files) ->
                files.mapNotNull { file ->
                    val text = file.readText()
                    when {
                        text.contains("androidx.lifecycle.ViewModel") ->
                            "$module: ${file.name} extends ViewModel, so it is a product slice"
                        text.isHiltModule() ->
                            "$module: ${file.name} is a Hilt module, so it owns app wiring"
                        else -> null
                    }
                }
            }

        assertTrue(
            offenders.isEmpty(),
            "A module exempted from the feature-to-feature rule as a design system must stay a " +
                "design system. If one of these is now deliberate, move it out of " +
                "DESIGN_SYSTEM_MODULES and declare its edges instead of widening the exemption:\n" +
                offenders.joinToString("\n") { "  $it" },
        )
    }

    @Test
    fun `feature declarations have not gone stale`() {
        val present =
            allEdges()
                .filter { isLayer(it.from, "feature") && isLayer(it.to, "feature") }
                .toSet()
        val stale = DECLARED_FEATURE_EDGES - present
        assertTrue(
            stale.isEmpty(),
            "DECLARED_FEATURE_EDGES still lists $stale, which no longer exists. Remove the " +
                "declaration so the exception list reflects reality — and treat removing the edge " +
                "as progress against B-006.",
        )
    }

    @Test
    fun `a feature module depends on core data only where it actually imports it`() {
        // B-020 closed: fifteen feature modules declared `projects.core.data` while importing
        // nothing from `ephyra.data.*`, and `feature/reader` needed it for exactly one test
        // file. Those edges are gone. This rule is what stops them coming back, and it is derived
        // from the sources rather than stored as a number, so it cannot be satisfied by editing
        // a baseline.
        //
        // It is deliberately *not* "features must not depend on core:data". Whether they may is
        // the `DATA-001I` ownership decision (B-027). What is not negotiable is declaring the
        // edge without using it: that is invisible coupling, because the feature's build file
        // implies a data dependency no source acknowledges.
        val offenders = buildFiles()
            .filter { it.path.replace(File.separatorChar, '/').contains("/feature/") }
            .mapNotNull { file ->
                val text = file.readText()
                if (!text.contains("projects.core.data")) return@mapNotNull null
                val module = file.parentFile.path.replace(File.separatorChar, '/')
                val mainUses = countImports(module, "src/main")
                val testUses = countImports(module, "src/test") + countImports(module, "src/androidTest")
                val productionScope = "implementation(projects.core.data)" in text ||
                    "api(projects.core.data)" in text
                if (productionScope && mainUses == 0) {
                    "feature/${file.parentFile.name} declares a production core.data edge but has " +
                        "$mainUses main-source imports of ephyra.data.*"
                } else if (!productionScope && mainUses == 0 && testUses == 0) {
                    "feature/${file.parentFile.name} declares a core.data edge used by nothing " +
                        "in main, test or androidTest"
                } else {
                    null
                }
            }

        assertTrue(
            offenders.isEmpty(),
            "Feature modules declare a `core:data` dependency they do not use:\n  " +
                offenders.joinToString("\n  ") +
                "\nRemove the edge, or narrow it to `testImplementation` when only a test uses " +
                "it. Unused edges are invisible coupling: the build file implies a data " +
                "dependency that no source acknowledges.",
        )
    }

    /** Counts `import ephyra.data.` lines in tracked Kotlin under [sourceDir] of [modulePath]. */
    private fun countImports(modulePath: String, sourceDir: String): Int =
        TrackedFiles.list(repositoryRoot())
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.path.replace(File.separatorChar, '/').contains("$modulePath/$sourceDir/") }
            .sumOf { file ->
                file.readLines().count { it.trimStart().startsWith("import ephyra.data.") }
            }

    /**
     * A declared feature-to-feature edge must be backed by a real import.
     *
     * This is the same rule as the `core:data` one, applied to the edges `B-020` declared as
     * debt. Twelve of the twenty-four declared edges had **no** import in main, test or
     * androidTest; they existed only in build files, so they read as coupling the code did not
     * have. They are removed.
     *
     * The twelve that remain are genuinely used -- `feature/updates` importing
     * `ephyra.feature.manga` seven times, `feature/more` importing `feature:settings` six --
     * and stay declared. A feature reaching another's internals is the real problem, and
     * `feature modules do not depend on each other` is what forces a new one to be routed
     * through a public navigation contract. This rule only stops the *unused* case: a declared
     * edge with nothing behind it is invisible coupling in the same way an unused
     * `core:data` edge was.
     */
    @Test
    fun `a declared feature-to-feature edge is backed by a real import`() {
        val offenders = mutableListOf<String>()
        for (edge in DECLARED_FEATURE_EDGES) {
            val from = edge.from.removePrefix(":").replace(':', '/')
            val to = edge.to.removePrefix(":").replace(':', '/')
            val targetPackage = "ephyra.${to.split('/').joinToString(".")}."
            val uses = TrackedFiles.list(repositoryRoot())
                .filter { it.isFile && it.extension == "kt" }
                // `TrackedFiles.list` roots each path at the repository, so `File.path` is
                // absolute. Comparing that against a relative prefix matched nothing and
                // reported all twelve genuinely used edges as unused -- which the compiler had
                // already disproved. Make the path relative before comparing.
                .map { it.relativeTo(repositoryRoot()).invariantSeparatorsPath }
                .filter { it.startsWith("$from/src/") }
                .map { File(repositoryRoot(), it) }
                .sumOf { file -> file.readLines().count { it.trimStart().startsWith("import $targetPackage") } }
            if (uses == 0) {
                offenders += "${edge.from} -> ${edge.to} is declared but nothing imports $targetPackage"
            }
        }
        assertTrue(
            offenders.isEmpty(),
            "Declared feature-to-feature edges with no import behind them:\n  " +
                offenders.joinToString("\n  ") +
                "\nEither remove the edge and its declaration, or make the dependency real.",
        )
    }

    @Test
    fun `presentation modules do not depend on feature modules`() {
        val offenders = allEdges()
            .filter { isLayer(it.from, "presentation") && isLayer(it.to, "feature") }
        assertTrue(
            offenders.isEmpty(),
            "Presentation is a shared layer; a feature dependency would make it a feature in " +
                "disguise. Offenders: $offenders",
        )
    }

    /**
     * True when [module] is, or is nested under, any of [layers].
     *
     * Module coordinates are canonical `:a:b` strings, so a bare `startsWith("core")` never matches
     * `:core:domain` — the leading colon. Each layer must therefore be compared as a path segment
     * boundary. This is a second defect the falsification probe exposed: even with correct edge
     * extraction, every prefix test here would have compared a colon-prefixed string against a
     * colon-less literal and silently reported no offenders.
     */
    private fun isLayer(module: String, vararg layers: String): Boolean {
        val segments = module.split(':').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return false
        return layers.any { layer ->
            layer == segments.first() || segments.drop(1).contains(layer)
        }
    }

    /**
     * The extractor and the layer test are themselves asserted, because the failure they had was
     * silent: a gate that cannot fail looks identical to a gate that is passing. If either of these
     * two breaks, the graph rules go back to reporting "no offenders" for the wrong reason and
     * nothing else in the suite would notice.
     */
    @Test
    fun `project references are extracted from the accessor form used in this repository`() {
        val text = """
            dependencies {
                implementation(projects.core.data)
                implementation(projects.feature.reader)
                implementation(projects.core.domain)
                api(projects.core)
            }
        """.trimIndent()
        assertEquals(
            listOf(":core:data", ":feature:reader", ":core:domain", ":core"),
            referencedProjects(text),
        )
    }

    @Test
    fun `layer matching respects module path boundaries`() {
        assertTrue(isLayer(":core:domain", "core"), "top-level layer")
        assertTrue(isLayer(":feature:reader", "feature"), "nested under a layer")
        assertTrue(!isLayer(":core:domain", "feature"), "a different layer")
        assertTrue(!isLayer(":core:domain", "corex"), "prefix must not match a partial segment")
    }

    /**
     * Proves the graph rules are load-bearing by asserting on the real tree that edges are actually
     * being found. A non-zero count is the minimum: it distinguishes "the graph is clean" from
     * "the graph is empty because extraction is broken", which are indistinguishable from the
     * outside.
     */
    @Test
    fun `the dependency graph is non-empty, so a clean result is meaningful`() {
        val edges = allEdges()
        assertTrue(
            edges.isNotEmpty(),
            "No project dependency edges were discovered. Every rule above asserts that no " +
                "offending edge exists, which is vacuously true when extraction returns nothing. " +
                "This guard exists so a future regression in edge extraction cannot be mistaken for " +
                "a passing architecture.",
        )
    }

    @Test
    fun `no module depends on the application module`() {
        val offenders = allEdges().filter { it.to == ":app" && it.from != ":app" }
        assertTrue(
            offenders.isEmpty(),
            "Only the application module may sit above the graph; nothing may depend on it. " +
                "Offenders: $offenders",
        )
    }

    @Test
    fun `the graph contains no self edges`() {
        val offenders = allEdges().filter { it.from == it.to }
        assertTrue(offenders.isEmpty(), "Self-referential project dependency: $offenders")
    }

    private fun allEdges(): List<Edge> {
        val root = repositoryRoot()
        return buildFiles().flatMap { file ->
            val modulePath = file.parentFile.relativeTo(root).path
            edgesFrom(modulePath)
        }
    }

    /**
     * The inbound edges to [DESIGN_SYSTEM_MODULES].
     *
     * Derived from the build files rather than listed, so adding a feature module cannot leave the
     * exemption half-populated. `lazy` because it walks the tree and the companion is initialised
     * before the first test runs.
     */
    private val designSystemEdges: Set<Edge> by lazy {
        val root = repositoryRoot()
        // Same path form `edgesFrom` produces: `feature/settings-ui` -> `:feature:settings-ui`. The
        // conversion is not cosmetic -- Edge equality is by string, so a slash-form path would never
        // match the real edge and the exemption would silently be empty.
        val featurePaths = buildFiles()
            .map { ":" + it.parentFile.relativeTo(root).path.replace('\\', '/').replace('/', ':') }
            .filter { it.startsWith(":feature:") }
            .toSet()
        DESIGN_SYSTEM_MODULES.flatMap { module ->
            featurePaths.map { Edge(it, module) }
        }.toSet()
    }

    @Test
    fun `a hyphenated module path is not truncated at the hyphen`() {
        // The bug this pins: the first STRING_REFERENCE was `(:[a-zA-Z:]+)`, which captured
        // `:feature:settings` from `project(":feature:settings-ui")`. That is worse than missing the
        // edge -- it reports an edge to a module that does not exist, so the graph looks complete
        // while being wrong about which module is depended on.
        val edges = referencedProjects("""implementation(project(":feature:settings-ui"))""")
        assertTrue(
            edges.contains(":feature:settings-ui"),
            "a hyphenated module path must survive parsing intact, got $edges",
        )
        assertTrue(
            !edges.contains(":feature:settings"),
            "the parser must not truncate a hyphenated name into a shorter real module, got $edges",
        )
    }

    private fun edgesFrom(modulePath: String): List<Edge> {
        val buildFile = File(File(repositoryRoot(), modulePath), "build.gradle.kts")
        if (!buildFile.isFile) return emptyList()
        val from = ":" + modulePath.replace('\\', '/').replace('/', ':')
        return referencedProjects(buildFile.readText())
            .distinct()
            .map { Edge(from, it) }
            .toList()
    }

    /**
     * Extracts every project this build script depends on, in canonical `:a:b` form.
     *
     * The repository uses Gradle's type-safe accessor form exclusively — `projects.core.data`,
     * `projects.feature.reader` — verified by scanning every tracked `build.gradle.kts`. The
     * `project(":a:b")` form does not occur and is still accepted.
     *
     * **This previously did not work, and the gate was inert because of it.** The old extraction was
     * `projects\.([a-zA-Z][a-zA-Z0-9_]*)` followed by `filter { it.startsWith(":") }`. That regex
     * captures a single identifier segment, so `projects.feature.reader` yielded the string
     * `"feature"`, which does not start with a colon and was discarded. Since the accessor form never
     * contains a colon, the filter removed *every* real edge, `allEdges()` was always empty, and all
     * five graph rules asserted over an empty list and therefore passed unconditionally.
     *
     * That is the failure mode `REBUILD_EXECUTION_GUIDE.md` Â§7 names: "A test that passes because
     * behavior is skipped is not passing." These rules were reported as the structural backstop for
     * the layering architecture, and they could not have failed. It was found by staging a
     * deliberate `core -> feature` violation and observing the gate stay green, not by reading the
     * code — which is the argument for keeping a falsification probe rather than trusting a green run.
     */
    private fun referencedProjects(text: String): List<String> {
        val fromAccessors = ACCESSOR_REFERENCE.findAll(text).map { match ->
            // `projects.core.data` -> "core.data"; a single segment becomes just "core".
            match.groupValues[1].replace('.', ':')
        }
        val fromStrings = STRING_REFERENCE.findAll(text).map { it.groupValues[1] }
        return (fromAccessors + fromStrings)
            .filter { it.isNotBlank() }
            .map { if (it.startsWith(":")) it else ":$it" }
            .toList()
    }

    private fun buildFiles(): List<File> = TrackedFiles.list(repositoryRoot())
        .filter { it.isFile && it.name == "build.gradle.kts" }
        .toList()

    /** Whether a file declares a Hilt module (`@Module` plus a Hilt install). */
    private fun String.isHiltModule(): Boolean =
        contains("@Module") && (
            contains("dagger.hilt") ||
                contains("com.google.dagger.hilt") ||
                contains("InstallIn")
            )

    /** Production Kotlin sources of a Gradle module path such as `:feature:settings-ui`. */
    private fun sourceFiles(module: String): List<File> {
        val dir = File(repositoryRoot(), module.removePrefix(":") + "/src/main")
        if (!dir.isDirectory) return emptyList()
        return dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    private fun repositoryRoot(): File {
        var directory: File? = File(".").absoluteFile
        while (directory != null && !File(directory, "settings.gradle.kts").exists()) {
            directory = directory.parentFile
        }
        return requireNotNull(directory) { "Could not locate repository root" }
    }

    private data class Edge(val from: String, val to: String) {
        override fun toString(): String = "$from -> $to"
    }

    private companion object {
        /**
         * The three project edges `core:domain` currently has.
         *
         * `core:domain` is meant to be the pure contract layer. These three edges predate that rule
         * and were invisible while the graph rules could not fail. They are recorded rather than
         * hidden: a new edge fails immediately, and a declaration that no longer matches reality
         * also fails, so the exception list cannot drift in either direction.
         *
         * Removing them is Phase 3 / `ARC-002` work — they are `B-006`-class debt with a named
         * replacement, not an accepted end state.
         */
        val DECLARED_CORE_DOMAIN_EDGES =
            setOf(
                Edge(":core:domain", ":coreMetadata"),
                Edge(":core:domain", ":core:common"),
                Edge(":core:domain", ":sourceApi"),
            )

        /**
         * Modules that are design systems rather than product slices.
         *
         * A design-system module is depended on *by* features and is meant to be: it owns the visual
         * vocabulary (widgets, tokens, shared layout) and no app state. Its inbound feature edges are
         * healthy, so they are not `B-006` debt and must not be listed there — that would make the
         * debt list false and would make extracting a design system look like a regression.
         *
         * Membership is load-bearing, so it is policed: `feature modules do not depend on each other`
         * exempts inbound edges to these modules, and `a design-system module cannot become a product
         * slice by accident` fails if any of them grows a ViewModel or a Hilt module. A design system
         * that starts owning product logic is a product slice and has to be declared as one.
         */
        val DESIGN_SYSTEM_MODULES = setOf(
            ":feature:settings-ui",
            ":presentation-designsystem",
        )

        /**
         * The feature-to-feature edges that exist today — the concrete form of ledger row
         * `B-006`, where sibling features reach into each other. They are the reason
         * `ROADMAP.md` rule 5 exists and why Phase 9 requires sibling-feature dependencies to
         * become an explicit allowlist of navigation contracts.
         *
         * Declaring them individually, rather than allowing a count, is the point: the count cannot
         * say *which* edges are wrong, and a new edge must fail even though twenty-four others are
         * tolerated. As each is replaced by a public contract, remove it here — the
         * `feature declarations have not gone stale` test makes the removal the prompt.
         *
         * **`:feature:settings -> :feature:settings-ui` is deliberately *not* in this set.** It is a
         * design-system edge, not a product-slice edge: `feature:settings-ui` holds the preference
         * widget vocabulary, the `Preference` model and the `SearchableSettings` contract, and has
         * zero ViewModels, zero Hilt and no app state. `B-006` is about one product slice reaching
         * into another's *internals* so neither can be deleted independently; a design system is
         * meant to be depended on by every screen that renders a preference. Classifying it as
         * `B-006` debt would make the debt list say something false, and would make the correct fix
         * (extract the design system) look like a regression.
         *
         * The distinction is enforced structurally by [DESIGN_SYSTEM_MODULES]: a module there may not
         * own a ViewModel or a Hilt module, so it cannot become a product slice by accident.
         */
        val DECLARED_FEATURE_EDGES =
            setOf(
                Edge(":feature:browse", ":feature:manga"),
                Edge(":feature:browse", ":feature:migration"),
                Edge(":feature:history", ":feature:manga"),
                Edge(":feature:history", ":feature:migration"),
                Edge(":feature:history", ":feature:reader"),
                Edge(":feature:manga", ":feature:reader"),
                Edge(":feature:manga", ":feature:migration"),
                Edge(":feature:more", ":feature:settings"),
                Edge(":feature:more", ":feature:manga"),
                Edge(":feature:settings", ":feature:category"),
                Edge(":feature:updates", ":feature:manga"),
                Edge(":feature:updates", ":feature:reader"),
            )

        /**
         * `projects.core.data`, `projects.feature.reader` — the full dotted accessor path, so a
         * nested module resolves to `core:data` rather than the bare first segment.
         */
        val ACCESSOR_REFERENCE = Regex("""projects\.((?:[a-zA-Z][a-zA-Z0-9_]*\.)*[a-zA-Z][a-zA-Z0-9_]*)""")

        /** `project(":core:data")` — not currently used in this repository, accepted anyway. */
        val STRING_REFERENCE = Regex("""project\("(:[a-zA-Z0-9:_-]+)"\)""")
    }
}
