package ephyra.feature.reader.presentation.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.core.graphics.alpha
import androidx.core.graphics.blue
import androidx.core.graphics.green
import androidx.core.graphics.red
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ephyra.domain.reader.service.ReaderPreferences.Companion.ColorFilterMode
import ephyra.feature.reader.setting.ReaderSettingsEvent
import ephyra.feature.reader.setting.ReaderSettingsViewModel
import ephyra.presentation.core.components.CheckboxItem
import ephyra.presentation.core.components.SettingsChipRow
import ephyra.presentation.core.components.SliderItem
import ephyra.presentation.core.i18n.stringResource

@Composable
internal fun ColumnScope.ColorFilterPage(ViewModel: ReaderSettingsViewModel) {
    val state by ViewModel.state.collectAsStateWithLifecycle()
    val onEvent = ViewModel::onEvent

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_custom_brightness),
        checked = state.customBrightness,
        onClick = { onEvent(ReaderSettingsEvent.SetCustomBrightness(!state.customBrightness)) },
    )

    /*
     * Sets the brightness of the screen. Range is [-75, 100].
     * From -75 to -1 a semi-transparent black view is shown at the top with the minimum brightness.
     * From 1 to 100 it sets that value as brightness.
     * 0 sets system brightness and hides the overlay.
     */
    if (state.customBrightness) {
        SliderItem(
            value = state.customBrightnessValue,
            valueRange = -75..100,
            steps = 0,
            label = stringResource(ephyra.app.core.common.R.string.pref_custom_brightness),
            onChange = { onEvent(ReaderSettingsEvent.SetCustomBrightnessValue(it)) },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
    }

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_custom_color_filter),
        checked = state.colorFilter,
        onClick = { onEvent(ReaderSettingsEvent.SetColorFilter(!state.colorFilter)) },
    )
    if (state.colorFilter) {
        val colorFilterValue = state.colorFilterValue
        SliderItem(
            value = colorFilterValue.red,
            valueRange = 0..255,
            steps = 0,
            label = stringResource(ephyra.app.core.common.R.string.color_filter_r_value),
            onChange = { newRValue ->
                onEvent(
                    ReaderSettingsEvent.SetColorFilterValue(getColorValue(colorFilterValue, newRValue, RED_MASK, 16)),
                )
            },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        SliderItem(
            value = colorFilterValue.green,
            valueRange = 0..255,
            steps = 0,
            label = stringResource(ephyra.app.core.common.R.string.color_filter_g_value),
            onChange = { newGValue ->
                onEvent(
                    ReaderSettingsEvent.SetColorFilterValue(getColorValue(colorFilterValue, newGValue, GREEN_MASK, 8)),
                )
            },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        SliderItem(
            value = colorFilterValue.blue,
            valueRange = 0..255,
            steps = 0,
            label = stringResource(ephyra.app.core.common.R.string.color_filter_b_value),
            onChange = { newBValue ->
                onEvent(
                    ReaderSettingsEvent.SetColorFilterValue(getColorValue(colorFilterValue, newBValue, BLUE_MASK, 0)),
                )
            },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        SliderItem(
            value = colorFilterValue.alpha,
            valueRange = 0..255,
            steps = 0,
            label = stringResource(ephyra.app.core.common.R.string.color_filter_a_value),
            onChange = { newAValue ->
                onEvent(
                    ReaderSettingsEvent.SetColorFilterValue(getColorValue(colorFilterValue, newAValue, ALPHA_MASK, 24)),
                )
            },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )

        SettingsChipRow(ephyra.app.core.common.R.string.pref_color_filter_mode) {
            ColorFilterMode.mapIndexed { index, it ->
                FilterChip(
                    selected = state.colorFilterMode == index,
                    onClick = { onEvent(ReaderSettingsEvent.SetColorFilterMode(index)) },
                    label = { Text(stringResource(it.first)) },
                )
            }
        }
    }

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_grayscale),
        checked = state.grayscale,
        onClick = { onEvent(ReaderSettingsEvent.SetGrayscale(!state.grayscale)) },
    )
    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_inverted_colors),
        checked = state.invertedColors,
        onClick = { onEvent(ReaderSettingsEvent.SetInvertedColors(!state.invertedColors)) },
    )
}

private fun getColorValue(currentColor: Int, color: Int, mask: Long, bitShift: Int): Int {
    return (color shl bitShift) or (currentColor and mask.inv().toInt())
}

private const val ALPHA_MASK: Long = 0xFF000000
private const val RED_MASK: Long = 0x00FF0000
private const val GREEN_MASK: Long = 0x0000FF00
private const val BLUE_MASK: Long = 0x000000FF
