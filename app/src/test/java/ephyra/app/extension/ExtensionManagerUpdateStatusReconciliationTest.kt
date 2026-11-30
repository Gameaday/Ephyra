package ephyra.app.extension

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ephyra.app.extension.api.ExtensionApi
import ephyra.app.extension.model.LoadResult
import ephyra.app.extension.util.ExtensionInstaller
import ephyra.app.extension.util.ExtensionLoader
import ephyra.core.common.core.security.SecurityPreferences
import ephyra.core.common.preference.Preference
import ephyra.domain.extension.interactor.TrustExtension
import ephyra.domain.extension.model.Extension
import ephyra.domain.source.service.SourcePreferences
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pins the update-flag reconciliation in [ExtensionManager.initExtensions].
 *
 * A reload scans the disk, and the loader cannot know about pending remote updates, so the
 * freshly loaded extensions all report `hasUpdate = false`. Publishing that map verbatim wiped
 * the update badges of every extension the user had not updated yet: with several updates
 * pending, updating one forced backing out and re-entering the screen to be offered the next
 * update. The reconciliation keeps a stale flag only while the freshly loaded version still has
 * a newer available version, so these two properties must hold together:
 *
 * 1. an extension that still has a pending update keeps its badge across a reload;
 * 2. an extension whose update was completed loses the stale badge (a naive "always union the
 *    stale flag" fix would pin the badge forever).
 */
@RunWith(RobolectricTestRunner::class)
// The repo convention pins 36 (the app's minimum): the merged test APK cannot parse below
// it, and running at the manifest's target (37) instead spins up a brand-new sandbox whose
// framework jar is not pre-fetched, which alone pushed the app test task past its
// 10-minute hung-suite gate.
@Config(sdk = [36])
class ExtensionManagerUpdateStatusReconciliationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun installedExt(pkg: String, versionCode: Long): Extension.Installed = Extension.Installed(
        name = pkg,
        pkgName = pkg,
        versionName = "1.0." + versionCode,
        versionCode = versionCode,
        libVersion = 1.6,
        lang = "en",
        isNsfw = false,
        pkgFactory = null,
        sources = emptyList(),
        icon = null,
        isShared = false,
    )

    private fun availableExt(pkg: String, versionCode: Long): Extension.Available = Extension.Available(
        name = pkg,
        pkgName = pkg,
        versionName = "1.0." + versionCode,
        versionCode = versionCode,
        libVersion = 1.6,
        lang = "en",
        isNsfw = false,
        sources = emptyList(),
        apkName = pkg + ".apk",
        iconUrl = "",
        repoUrl = "",
    )

    private fun newManager(
        loader: ExtensionLoader,
        api: ExtensionApi,
    ): ExtensionManager {
        val preferences = mockk<SourcePreferences>(relaxed = true)
        // A relaxed mock answers `enabledLanguages()` with a chained mock that has lost
        // Preference's type argument, so its generic members answer `java.lang.Object` and
        // production dies casting that to Set (the suite's second run found it in
        // `enableAdditionalSubLanguages`). The preference is stubbed with a typed mock whose
        // answers are real values; `isSet() = true` also parks the first-run sub-language
        // enablement the tests don't exercise.
        val enabledLanguages = mockk<Preference<Set<String>>>(relaxed = true)
        every { preferences.enabledLanguages() } returns enabledLanguages
        every { enabledLanguages.isSet() } returns true
        every { enabledLanguages.defaultValue() } returns emptySet()
        every { enabledLanguages.set(any()) } just Runs
        return ExtensionManager(
            context = context,
            preferences = preferences,
            trustExtension = mockk(relaxed = true),
            securityPreferences = mockk(relaxed = true),
            extensionLoader = loader,
            api = api,
            installer = mockk(relaxed = true),
        )
    }

    /** The reload lands on the manager's own scope; wait for the map entry to be replaced. */
    private fun awaitReplaced(
        manager: ExtensionManager,
        pkg: String,
        oldInstance: Extension.Installed?,
    ): Extension.Installed = runBlocking {
        withTimeout(15_000) {
            var current = manager.installedExtensionsState.value[pkg]
            while (current === oldInstance) {
                delay(10)
                current = manager.installedExtensionsState.value[pkg]
            }
            checkNotNull(current) { "extension " + pkg + " disappeared from the installed map" }
        }
    }

    @Test
    fun `reload keeps the update flag of extensions that still have a pending update`() {
        val bOnDisk = installedExt("b", 1)
        val cOnDisk = installedExt("c", 1)
        val loader = mockk<ExtensionLoader>(relaxed = true)
        val api = mockk<ExtensionApi>(relaxed = true)
        coEvery { loader.loadExtensions(any()) } returnsMany listOf(
            listOf(LoadResult.Success(bOnDisk), LoadResult.Success(cOnDisk)),
            // The post-reload scan returns fresh instances: the loader has no notion of
            // pending remote updates, so both report hasUpdate = false.
            listOf(LoadResult.Success(bOnDisk.copy()), LoadResult.Success(cOnDisk.copy())),
        )
        coEvery { api.findExtensions() } returns listOf(availableExt("b", 2), availableExt("c", 2))

        val manager = newManager(loader, api)
        runBlocking {
            // Bounded: if init never completes in this environment the test must fail
            // here with a name, not hang the suite until the task-level stop.
            withTimeout(15_000) { manager.isInitialized.first { it } }
            manager.findAvailableExtensions()
        }
        val bWithFlag = manager.installedExtensionsState.value.getValue("b")
        val cWithFlag = manager.installedExtensionsState.value.getValue("c")
        // JUnit4 reads assertTrue(String, Boolean): the message comes first.
        assertTrue("setup: b should carry a pending-update flag", bWithFlag.hasUpdate)
        assertTrue("setup: c should carry a pending-update flag", cWithFlag.hasUpdate)

        manager.reloadExtensions()
        val bAfter = awaitReplaced(manager, "b", bWithFlag)
        val cAfter = awaitReplaced(manager, "c", cWithFlag)

        assertTrue("b still has a pending update; the reload must not clear its badge", bAfter.hasUpdate)
        assertTrue("c still has a pending update; the reload must not clear its badge", cAfter.hasUpdate)
    }

    @Test
    fun `reload drops the update flag of an extension whose update was completed`() {
        val loader = mockk<ExtensionLoader>(relaxed = true)
        val api = mockk<ExtensionApi>(relaxed = true)
        coEvery { loader.loadExtensions(any()) } returnsMany listOf(
            listOf(LoadResult.Success(installedExt("a", 0))),
            // The update was installed: the disk scan now returns the new version.
            listOf(LoadResult.Success(installedExt("a", 1))),
        )
        // The remote catalogue offers version 1: stale for the v0 install, current for the v1.
        coEvery { api.findExtensions() } returns listOf(availableExt("a", 1))

        val manager = newManager(loader, api)
        runBlocking {
            // Bounded: if init never completes in this environment the test must fail
            // here with a name, not hang the suite until the task-level stop.
            withTimeout(15_000) { manager.isInitialized.first { it } }
            manager.findAvailableExtensions()
        }
        val aWithFlag = manager.installedExtensionsState.value.getValue("a")
        assertTrue("setup: a should carry a pending-update flag", aWithFlag.hasUpdate)

        manager.reloadExtensions()
        val aAfter = awaitReplaced(manager, "a", aWithFlag)

        assertFalse(
            "a was updated to the available version; the stale badge must not survive the reload",
            aAfter.hasUpdate,
        )
    }
}
