package ephyra.feature.updates

import ephyra.core.common.preference.Preference
import ephyra.core.common.preference.TriState
import ephyra.domain.updates.service.UpdatesPreferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UpdatesSettingsViewModelTest {

    private val updatesPreferences: UpdatesPreferences = mockk(relaxed = true)
    private val filterDownloadedPref: Preference<TriState> = mockk(relaxed = true)
    private val filterExcludedScanlatorsPref: Preference<Boolean> = mockk(relaxed = true)

    private val testDispatcher = UnconfinedTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        // The ViewModel reads an initial snapshot of every preference synchronously in its
        // constructor (`getSync()`). A relaxed mock returns a bare Object for the generic
        // `getSync()`, so each preference must stub it with a correctly-typed default or the
        // constructor's cast throws ClassCastException.
        every { filterDownloadedPref.getSync() } returns TriState.DISABLED
        every { filterExcludedScanlatorsPref.getSync() } returns false
        every { updatesPreferences.filterDownloaded() } returns filterDownloadedPref
        every { updatesPreferences.filterExcludedScanlators() } returns filterExcludedScanlatorsPref
        every { updatesPreferences.filterUnread() } returns preference(TriState.DISABLED)
        every { updatesPreferences.filterStarted() } returns preference(TriState.DISABLED)
        every { updatesPreferences.filterBookmarked() } returns preference(TriState.DISABLED)
    }

    /** A relaxed [Preference] whose synchronous read returns [value]. */
    private fun <T> preference(value: T): Preference<T> = mockk(relaxed = true) {
        every { getSync() } returns value
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state is UpdatesSettingsState`() = runTest {
        val viewModel = UpdatesSettingsViewModel(updatesPreferences)
        assertTrue(viewModel.settingsState.value is UpdatesSettingsState)
    }

    @Test
    fun `ToggleFilter toggles TriState preference`() = runTest {
        coEvery { filterDownloadedPref.get() } returns TriState.DISABLED
        val viewModel = UpdatesSettingsViewModel(updatesPreferences)

        viewModel.onEvent(UpdatesSettingsScreenEvent.ToggleFilter(UpdatesFilter.DOWNLOADED))

        coVerify { filterDownloadedPref.set(TriState.ENABLED_IS) }
    }

    @Test
    fun `ToggleExcludedScanlators toggles boolean preference`() = runTest {
        coEvery { filterExcludedScanlatorsPref.get() } returns false
        val viewModel = UpdatesSettingsViewModel(updatesPreferences)

        viewModel.onEvent(UpdatesSettingsScreenEvent.ToggleExcludedScanlators)

        coVerify { filterExcludedScanlatorsPref.set(true) }
    }
}
