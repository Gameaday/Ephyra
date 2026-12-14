package ephyra.app.architecture

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Holds `REL-001` in place: the release path is gated by a strict build that re-runs the unit
 * suite and verifies the signed artifact, and the publish paths never depend on the emulator gate
 * that cannot boot on GitHub runners.
 *
 * # Why this exists
 *
 * `release.yml` built, signed and published whatever a tag pointed at with no verification on the
 * tag path — the exact failure `REL-001` names. An earlier cut fixed this by making the release
 * path *consume* a check-run verdict for the tagged SHA through a `require-green-checks` composite
 * action. That verdict read was structurally broken: the check runs it polled are produced by
 * `build.yml`, which triggers on `pull_request` and `push` to `main` but never on a `v*` tag, so a
 * freshly pushed tag had no check runs for its SHA and the gate failed closed on every gate
 * ("has no check run"). "Wait for greens" cannot gate a tag that no green was ever produced for.
 *
 * # What replaced it (owner decision, 2026-12-14)
 *
 * Stable releases are gated by tagging plus a strict build, not by polling for greens. The release
 * `build` job re-runs the unit suite (`testDebugUnitTest`) and verifies the signed artifact
 * (signature, `versionName` against the tag, R8 mapping) before anything is published. The tree is
 * compile-safe and already gated on `main` by `build.yml`; the tag path is the strict rebuild.
 *
 * # What this deliberately does not assert
 *
 * It does not assert that the checks pass — that is what the build steps are for. It asserts the
 * structure of the publish paths: the release `build` job runs the suite and verifies the artifact,
 * and neither publish path references the connected-instrumentation gate, which fails at emulator
 * boot on GitHub runners (`B-050`) and would turn every publish red for a reason unrelated to the
 * code — the inert-gate failure mode `connected-instrumentation.yml`'s own header documents.
 *
 * The nightly is *cadence-triggered, never push-triggered*, so an arbitrary push can never ride an
 * ungated path straight to a release channel.
 */
class ReleaseGateTest {

    private val workflows: Map<String, String> by lazy {
        val dir = File(repositoryRoot(), WORKFLOW_DIR)
        assertTrue(dir.isDirectory, "$WORKFLOW_DIR is missing")
        dir.listFiles { file -> file.extension == "yml" || file.extension == "yaml" }
            .orEmpty()
            .associate { it.name to it.readText() }
    }

    @Test
    fun `the release path is gated by a strict build that runs the unit suite`() {
        val release = workflows.getValue(RELEASE_WORKFLOW)

        val buildJob = jobBlock(release, BUILD_JOB)
        assertTrue(buildJob.isNotEmpty(), "could not locate the `$BUILD_JOB` job in $RELEASE_WORKFLOW")
        assertTrue(
            UNIT_TEST_TASK.containsMatchIn(buildJob),
            "the `$BUILD_JOB` job does not run $UNIT_TEST_TASK_TEXT, so a tag can ship a commit " +
                "whose unit suite was never executed on the release path",
        )

        // The strict build must not be bypassable behind a job that can be skipped. The build job
        // depends only on `get_tag` (the tag extractor); it must not gain a `needs:` on a gate that
        // could mark it `skipped` and publish nothing while reporting green.
        val needs = needsOf(buildJob)
        assertTrue(
            needs.all { it == GET_TAG_JOB },
            "the `$BUILD_JOB` job declares `needs:` outside [$GET_TAG_JOB] ($needs); the strict " +
                "build must run on the tag path, not be skippable behind another job",
        )
    }

    @Test
    fun `the nightly publish is cadence-triggered, never push-triggered`() {
        // Owner decision (2026-11-16): the nightly is deliberately ungated — it publishes the
        // state of `main` on a cadence instead of consuming the gate verdict. The invariant that
        // keeps that acceptable is the trigger surface: an installable APK may only be produced
        // by the schedule or an explicit maintainer dispatch, never as an automatic side effect
        // of a push (which the PR gate has not verified at push time).
        val nightly = workflows.getValue(NIGHTLY_WORKFLOW)
        val on = onBlock(nightly)
        assertTrue(
            "schedule" in on && "workflow_dispatch" in on,
            "$NIGHTLY_WORKFLOW must be triggered by `schedule` and `workflow_dispatch`; its " +
                "`on:` block was:\n$on",
        )
        assertTrue(
            "push" !in on,
            "$NIGHTLY_WORKFLOW is push-triggered; an unverified push to main would ship an " +
                "installable APK without ever passing the PR gate",
        )
    }

    @Test
    fun `the publish paths do not depend on the emulator gate that cannot boot`() {
        // B-050: the API 35 emulator does not boot on GitHub runners. Wiring that gate into a
        // publish path would fail every run for a reason unrelated to the code. The connected
        // gate stays labelled unserviceable in its own workflow; publish paths stay away from it.
        for (name in listOf(RELEASE_WORKFLOW, NIGHTLY_WORKFLOW)) {
            val workflow = workflows.getValue(name)
            assertTrue(
                CONNECTED_TASK !in workflow,
                "$name invokes $CONNECTED_TASK; the runner emulator does not boot (B-050), so this " +
                    "gate cannot run and must not be wired into a publish path",
            )
            assertTrue(
                CONNECTED_WORKFLOW !in workflow,
                "$name references $CONNECTED_WORKFLOW; a publish must not depend on the " +
                    "unserviceable emulator gate (B-050)",
            )
        }
    }

    @Test
    fun `the release artifact is verified before it is published`() {
        val release = workflows.getValue(RELEASE_WORKFLOW)
        val buildJob = jobBlock(release, BUILD_JOB)
        assertTrue(buildJob.isNotEmpty(), "could not locate the `$BUILD_JOB` job in $RELEASE_WORKFLOW")

        // A signing step can succeed while producing an artifact that is not verifiable, is not
        // the version the tag claims, or ships without the mapping that de-obfuscates its
        // crashes. Each assertion names executable content of the job, not its comments.
        assertTrue(
            SIGNATURE_VERIFY in buildJob,
            "the release build does not invoke apksigner verify on the signed APKs",
        )
        assertTrue(
            VERSION_EXTRACT in buildJob,
            "the release build does not read the APK's versionName, so the tag cannot be checked against it",
        )
        assertTrue(
            MAPPING_GATE in buildJob,
            "the release build does not require the R8 mapping before publishing",
        )
    }

    @Test
    fun `every publish workflow is accounted for rather than silently ignored`() {
        assertTrue(workflows.isNotEmpty(), "no workflow files were found")
        assertTrue(
            workflows.containsKey(RELEASE_WORKFLOW) && workflows.containsKey(NIGHTLY_WORKFLOW),
            "$RELEASE_WORKFLOW or $NIGHTLY_WORKFLOW is missing; these rules would pass vacuously",
        )
    }

    /**
     * The `needs:` list of a single job block. Copied from `WorkflowRedundancyTest` rather than
     * shared: these are file-reading gates whose helpers must stay independently readable, and a
     * common helper would make one test the load-bearing dependency of the other.
     */
    private fun needsOf(job: String): List<String> =
        job.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("needs:") }
            ?.substringAfter("needs:")
            ?.trim()
            ?.trim('[', ']', ' ')
            ?.split(',')
            ?.map { it.trim().trim('"', '\'') }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

    /**
     * The YAML body of a job, from its key to the next job or top-level key. Copied from
     * `WorkflowRedundancyTest` for the same reason as [needsOf].
     */
    private fun jobBlock(workflow: String, job: String): String {
        val lines = workflow.lines()
        val start = lines.indexOfFirst { it.trimEnd() == "  $job:" }
        if (start == -1) return ""

        val body = StringBuilder()
        for (i in start + 1 until lines.size) {
            val line = lines[i]
            val isJobKey = JOB_KEY.matches(line)
            val isTopLevelKey = TOP_LEVEL_KEY.matches(line)
            if (isJobKey || isTopLevelKey) break
            body.appendLine(line)
        }
        return body.toString()
    }

    /**
     * The YAML body of the top-level `on:` (trigger) block. Same deliberate naivety as
     * [jobBlock]: these are file-reading gates whose helpers stay independently readable.
     */
    private fun onBlock(workflow: String): String {
        val lines = workflow.lines()
        val start = lines.indexOfFirst { it.trimEnd() == "on:" }
        if (start == -1) return ""
        val body = StringBuilder()
        for (i in start + 1 until lines.size) {
            val line = lines[i]
            if (TOP_LEVEL_KEY.matches(line)) break
            body.appendLine(line)
        }
        return body.toString()
    }

    private fun repositoryRoot(): File {
        var directory: File? = File(".").absoluteFile
        while (directory != null && !File(directory, "settings.gradle.kts").exists()) {
            directory = directory.parentFile
        }
        return requireNotNull(directory) { "Could not locate repository root" }
    }

    private companion object {
        const val WORKFLOW_DIR = ".github/workflows"
        const val RELEASE_WORKFLOW = "release.yml"
        const val NIGHTLY_WORKFLOW = "nightly.yml"
        const val BUILD_JOB = "build"
        const val GET_TAG_JOB = "get_tag"
        const val UNIT_TEST_TASK_TEXT = "testDebugUnitTest"
        val UNIT_TEST_TASK = Regex("""gradlew(?:\.bat)?[^\n]*\btestDebugUnitTest\b""")
        const val CONNECTED_TASK = "connectedDebugAndroidTest"
        const val CONNECTED_WORKFLOW = "connected-instrumentation"
        const val SIGNATURE_VERIFY = "\"\${APKSIGNER}\" verify"
        const val VERSION_EXTRACT = "versionName='"
        const val MAPPING_GATE = "mapping.txt"
        val JOB_KEY = Regex("""^ {2}[A-Za-z0-9_-]+:""")
        val TOP_LEVEL_KEY = Regex("""^[A-Za-z0-9_-]+:""")
    }
}
