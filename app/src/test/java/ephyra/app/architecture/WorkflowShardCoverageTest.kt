package ephyra.app.architecture

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Keeps the CI test shards honest: every module that owns a `src/test` source set is
 * assigned to exactly one shard, so no module's tests are silently dropped when the
 * suite is sharded across parallel runners.
 *
 * # Why this exists
 *
 * `build.yml` runs `testDebugUnitTest` as a matrix over module groups. A module added
 * to `settings.gradle.kts` but forgotten in the matrix would still compile as a
 * dependency, yet never have its *own* tests run -- a gate that cannot fail, the exact
 * inert-gate failure mode this programme has hit repeatedly (see `BUILD_HEALTH.md`). This
 * asserts the coverage structurally: the set of test-bearing modules equals the set the
 * matrix assigns, with no module in two shards.
 *
 * It is deliberately a coverage rule, not a count: adding a module with tests forces a
 * shard assignment, and retiring one relaxes it, with no number to edit.
 */
class WorkflowShardCoverageTest {

    @Test
    fun `every module with tests is assigned to exactly one shard`() {
        val root = repositoryRoot()

        val testModules = testBearingModules(root)
        assertTrue(testModules.isNotEmpty(), "no modules with a src/test source set were found")

        val assigned = matrixModules(root)
        assertTrue(assigned.isNotEmpty(), "no modules were found in the build.yml test matrix")

        val duplicates = assigned.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        assertTrue(duplicates.isEmpty(), "modules assigned to more than one shard: $duplicates")

        val missing = testModules - assigned
        assertTrue(
            missing.isEmpty(),
            "modules with a src/test source set but no shard (their tests would never run): $missing",
        )
    }

    /** Modules declared by `include(...)` in `settings.gradle.kts` that own a `src/test` dir. */
    private fun testBearingModules(root: File): Set<String> =
        includeModules(root)
            .filter { module ->
                // Strip the leading `:` so the path is relative (`app`, `core/archive`) and never
                // starts with a separator -- a leading separator is a drive-root path on Windows.
                val relative = module.removePrefix(":").replace(":", File.separator)
                File(root, relative + File.separator + "src" + File.separator + "test").isDirectory
            }
            .toSet()

    private fun includeModules(root: File): List<String> {
        val settings = File(root, "settings.gradle.kts").readText()
        return Regex("""include\("(:[^"]+)"\)""")
            .findAll(settings)
            .map { it.groupValues[1] }
            .toList()
    }

    /** Every module token across all `modules:` lines of the build.yml test matrix. */
    private fun matrixModules(root: File): Set<String> {
        val build = File(root, ".github/workflows/build.yml").readText()
        // Normal (escaped) string, not a raw string: the pattern ends with a `"`, and a raw
        // string cannot end in a quote without the closing `"""` being miscounted.
        return Regex("modules:\\s*\"([^\"]+)\"")
            .findAll(build)
            .flatMap { it.groupValues[1].split(" ") }
            .filter { it.isNotBlank() }
            .toSet()
    }

    private fun repositoryRoot(): File {
        var directory: File? = File(".").absoluteFile
        while (directory != null && !File(directory, "settings.gradle.kts").exists()) {
            directory = directory.parentFile
        }
        return requireNotNull(directory) { "Could not locate repository root" }
    }
}
