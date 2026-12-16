package ephyra.feature.reader.setting

import ephyra.core.common.preference.InMemoryPreferenceStore
import ephyra.domain.reader.model.ReaderOrientation
import ephyra.domain.reader.model.ReadingMode
import ephyra.domain.reader.service.ReaderPreferences
import ephyra.feature.reader.ReaderViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * The stub-bounds handler owns the min <= max invariant the merge policy relies on: the
 * merge pass fail-closes on an inverted range, which would silently stop merging. The
 * RangeSlider cannot emit an inverted pair, but the event is public API, so the view model
 * sorts rather than trusts — and the persisted preferences and the sheet state must stay in
 * agreement. With no manga in [ReaderViewModel.State], the writes land on the default keys.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReaderSettingsViewModelTest {

    @Test
    fun `well-ordered bounds are persisted and echoed unchanged`() = runTest(UnconfinedTestDispatcher()) {
        val preferences = ReaderPreferences(InMemoryPreferenceStore())
        val viewModel = ReaderSettingsViewModel(
            scope = backgroundScope,
            readerState = MutableStateFlow(ReaderViewModel.State()),
            onChangeReadingMode = {},
            onChangeOrientation = {},
            preferences = preferences,
        )

        viewModel.onEvent(ReaderSettingsEvent.SetSmartMergeBounds(minPercent = 20, maxPercent = 60))

        assertEquals(0.2f, preferences.smartMergeMinHeightFraction(null))
        assertEquals(0.6f, preferences.smartMergeMaxHeightFraction(null))
        assertEquals(20, viewModel.state.value.smartMergeMinHeightPercent)
        assertEquals(60, viewModel.state.value.smartMergeMaxHeightPercent)
    }

    @Test
    fun `an inverted bounds pair is normalized to min then max`() = runTest(UnconfinedTestDispatcher()) {
        val preferences = ReaderPreferences(InMemoryPreferenceStore())
        val viewModel = ReaderSettingsViewModel(
            scope = backgroundScope,
            readerState = MutableStateFlow(ReaderViewModel.State()),
            onChangeReadingMode = {},
            onChangeOrientation = {},
            preferences = preferences,
        )

        viewModel.onEvent(ReaderSettingsEvent.SetSmartMergeBounds(minPercent = 70, maxPercent = 40))

        assertEquals(0.4f, preferences.smartMergeMinHeightFraction(null))
        assertEquals(0.7f, preferences.smartMergeMaxHeightFraction(null))
        assertEquals(40, viewModel.state.value.smartMergeMinHeightPercent)
        assertEquals(70, viewModel.state.value.smartMergeMaxHeightPercent)
    }
}
