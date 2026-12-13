package ephyra.feature.reader.presentation.settings

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ephyra.domain.reader.service.ReaderPreferences
import ephyra.feature.reader.setting.ReaderSettingsEvent
import ephyra.feature.reader.setting.ReaderSettingsViewModel
import ephyra.presentation.core.components.CheckboxItem
import ephyra.presentation.core.components.SettingsChipRow
import ephyra.presentation.core.components.SliderItem
import ephyra.presentation.core.i18n.pluralStringResource
import ephyra.presentation.core.i18n.stringResource
import ephyra.presentation.core.util.system.hasDisplayCutout

private val themes = listOf(
    ephyra.app.core.common.R.string.black_background to 1,
    ephyra.app.core.common.R.string.gray_background to 2,
    ephyra.app.core.common.R.string.white_background to 0,
    ephyra.app.core.common.R.string.automatic_background to 3,
)

private val flashColors = listOf(
    ephyra.app.core.common.R.string.pref_flash_style_black to ReaderPreferences.FlashColor.BLACK,
    ephyra.app.core.common.R.string.pref_flash_style_white to ReaderPreferences.FlashColor.WHITE,
    ephyra.app.core.common.R.string.pref_flash_style_white_black to ReaderPreferences.FlashColor.WHITE_BLACK,
)

@Composable
internal fun ColumnScope.GeneralPage(ViewModel: ReaderSettingsViewModel) {
    val state by ViewModel.state.collectAsStateWithLifecycle()
    val onEvent = ViewModel::onEvent

    SettingsChipRow(ephyra.app.core.common.R.string.pref_reader_theme) {
        themes.map { (labelRes, value) ->
            FilterChip(
                selected = state.readerTheme == value,
                onClick = { onEvent(ReaderSettingsEvent.SetReaderTheme(value)) },
                label = { Text(stringResource(labelRes)) },
            )
        }
    }

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_show_page_number),
        checked = state.showPageNumber,
        onClick = { onEvent(ReaderSettingsEvent.SetShowPageNumber(!state.showPageNumber)) },
    )

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_fullscreen),
        checked = state.fullscreen,
        onClick = { onEvent(ReaderSettingsEvent.SetFullscreen(!state.fullscreen)) },
    )

    if (LocalActivity.current?.hasDisplayCutout() == true && state.fullscreen) {
        CheckboxItem(
            label = stringResource(ephyra.app.core.common.R.string.pref_cutout_short),
            checked = state.drawUnderCutout,
            onClick = { onEvent(ReaderSettingsEvent.SetDrawUnderCutout(!state.drawUnderCutout)) },
        )
    }

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_keep_screen_on),
        checked = state.keepScreenOn,
        onClick = { onEvent(ReaderSettingsEvent.SetKeepScreenOn(!state.keepScreenOn)) },
    )

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_read_with_long_tap),
        checked = state.readWithLongTap,
        onClick = { onEvent(ReaderSettingsEvent.SetReadWithLongTap(!state.readWithLongTap)) },
    )

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_always_show_chapter_transition),
        checked = state.alwaysShowChapterTransition,
        onClick = { onEvent(ReaderSettingsEvent.SetAlwaysShowChapterTransition(!state.alwaysShowChapterTransition)) },
    )

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_page_transitions),
        checked = state.pageTransitions,
        onClick = { onEvent(ReaderSettingsEvent.SetPageTransitions(!state.pageTransitions)) },
    )

    SettingsChipRow(ephyra.app.core.common.R.string.pref_slider_nav_mode) {
        FilterChip(
            selected = state.sliderNavMode == ReaderPreferences.SLIDER_NAV_INSTANT,
            onClick = { onEvent(ReaderSettingsEvent.SetSliderNavMode(ReaderPreferences.SLIDER_NAV_INSTANT)) },
            label = { Text(stringResource(ephyra.app.core.common.R.string.slider_nav_instant)) },
        )
        FilterChip(
            selected = state.sliderNavMode == ReaderPreferences.SLIDER_NAV_SMOOTH,
            onClick = { onEvent(ReaderSettingsEvent.SetSliderNavMode(ReaderPreferences.SLIDER_NAV_SMOOTH)) },
            label = { Text(stringResource(ephyra.app.core.common.R.string.slider_nav_smooth)) },
        )
    }

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_show_seek_bar_preview),
        checked = state.showSeekBarPreview,
        onClick = { onEvent(ReaderSettingsEvent.SetShowSeekBarPreview(!state.showSeekBarPreview)) },
    )

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_flash_page),
        checked = state.flashOnPageChange,
        onClick = { onEvent(ReaderSettingsEvent.SetFlashOnPageChange(!state.flashOnPageChange)) },
    )
    if (state.flashOnPageChange) {
        SliderItem(
            value = state.flashDurationMillis / ReaderPreferences.MILLI_CONVERSION,
            valueRange = 1..15,
            label = stringResource(ephyra.app.core.common.R.string.pref_flash_duration),
            valueString = stringResource(
                ephyra.app.core.common.R.string.pref_flash_duration_summary,
                state.flashDurationMillis,
            ),
            onChange = {
                onEvent(ReaderSettingsEvent.SetFlashDurationMillis(it * ReaderPreferences.MILLI_CONVERSION))
            },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        SliderItem(
            value = state.flashPageInterval,
            valueRange = 1..10,
            label = stringResource(ephyra.app.core.common.R.string.pref_flash_page_interval),
            valueString = pluralStringResource(
                ephyra.app.core.common.R.plurals.pref_pages,
                state.flashPageInterval,
                state.flashPageInterval,
            ),
            onChange = { onEvent(ReaderSettingsEvent.SetFlashPageInterval(it)) },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        SettingsChipRow(ephyra.app.core.common.R.string.pref_flash_with) {
            flashColors.map { (labelRes, value) ->
                FilterChip(
                    selected = state.flashColor == value,
                    onClick = { onEvent(ReaderSettingsEvent.SetFlashColor(value)) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }
    }
}
