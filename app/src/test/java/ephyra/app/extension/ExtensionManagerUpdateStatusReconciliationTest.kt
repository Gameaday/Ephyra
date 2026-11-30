package ephyra.app.extension

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ephyra.app.extension.api.ExtensionApi
import ephyra.app.extension.model.LoadResult
import ephyra.app.extension.util.ExtensionInstaller
import ephyra.app.extension.util.ExtensionLoader
import ephyra.core.common.core.security.SecurityPreferences
import ephyra.domain.extension.interactor.TrustExtension
import ephyra.domain.extension.model.Extension
import ephyra.domain.source.model.SourcePreferences
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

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
@Config(sdk = [34])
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
    ): ExtensionManager = ExtensionManager(
        context = context,
        preferences = mockk(relaxed = true),
        trustExtension = mockk(relaxed = true),
        securityPreferences = mockk(relaxed = true),
        extensionLoader = loader,
        api = api,
        installer = mockk(relaxed = true),
    )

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
    @Timeout(60, unit = TimeUnit.SECONDS)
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
            manager.isInitialized.first { it }
            manager.findAvailableExtensions()
        }
        val bWithFlag = manager.installedExtensionsState.value.getValue("b")
        val cWithFlag = manager.installedExtensionsState.value.getValue("c")
        assertTrue(bWithFlag.hasUpdate, "setup: b should carry a pending-update flag")
        assertTrue(cWithFlag.hasUpdate, "setup: c should carry a pending-update flag")

        manager.reloadExtensions()
        val bAfter = awaitReplaced(manager, "b", bWithFlag)
        val cAfter = awaitReplaced(manager, "c", cWithFlag)

        assertTrue(bAfter.hasUpdate, "b still has a pending update; the reload must not clear its badge")
        assertTrue(cAfter.hasUpdate, "c still has a pending update; the reload must not clear its badge")
    }

    @Test
    @Timeout(60, unit = TimeUnit.SECONDS)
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
            manager.isInitialized.first { it }
            manager.findAvailableExtensions()
        }
        val aWithFlag = manager.installedExtensionsState.value.getValue("a")
        assertTrue(aWithFlag.hasUpdate, "setup: a should carry a pending-update flag")

        manager.reloadExtensions()
        val aAfter = awaitReplaced(manager, "a", aWithFlag)

        assertFalse(
            aAfter.hasUpdate,
            "a was updated to the available version; the stale badge must not survive the reload",
        )
    }
}
