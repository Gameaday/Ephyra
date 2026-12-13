package ephyra.feature.reader.presentation.settings

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ephyra.domain.manga.model.Manga
import ephyra.domain.reader.model.ReaderOrientation
import ephyra.domain.reader.model.ReadingMode
import ephyra.domain.reader.service.ReaderPreferences
import ephyra.feature.reader.setting.ReaderSettingsEvent
import ephyra.feature.reader.setting.ReaderSettingsViewModel
import ephyra.feature.reader.setting.icon
import ephyra.feature.reader.setting.iconRes
import ephyra.feature.reader.viewer.webtoon.WebtoonViewer
import ephyra.presentation.core.components.CheckboxItem
import ephyra.presentation.core.components.HeadingItem
import ephyra.presentation.core.components.SettingsChipRow
import ephyra.presentation.core.components.SliderItem
import ephyra.presentation.core.i18n.stringResource
import java.text.NumberFormat

@Composable
internal fun ColumnScope.ReadingModePage(ViewModel: ReaderSettingsViewModel) {
    HeadingItem(ephyra.app.core.common.R.string.pref_category_for_this_series)
    val manga by ViewModel.mangaFlow.collectAsStateWithLifecycle()

    val readingMode = remember(manga) { ReadingMode.fromPreference(manga?.readingMode?.toInt()) }
    SettingsChipRow(ephyra.app.core.common.R.string.pref_category_reading_mode) {
        ReadingMode.entries.map {
            FilterChip(
                selected = it == readingMode,
                onClick = { ViewModel.onChangeReadingMode(it) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(it.iconRes),
                        contentDescription = null,
                        modifier = Modifier.size(FilterChipDefaults.IconSize),
                    )
                },
                label = { Text(stringResource(it.stringRes)) },
            )
        }
    }

    val orientation = remember(manga) { ReaderOrientation.fromPreference(manga?.readerOrientation?.toInt()) }
    SettingsChipRow(ephyra.app.core.common.R.string.rotation_type) {
        ReaderOrientation.entries.map {
            FilterChip(
                selected = it == orientation,
                onClick = { ViewModel.onChangeOrientation(it) },
                leadingIcon = {
                    Icon(
                        imageVector = it.icon,
                        contentDescription = null,
                        modifier = Modifier.size(FilterChipDefaults.IconSize),
                    )
                },
                label = { Text(stringResource(it.stringRes)) },
            )
        }
    }

    val viewer by ViewModel.viewerFlow.collectAsStateWithLifecycle()
    if (viewer is WebtoonViewer) {
        WebtoonViewerSettings(ViewModel)
    } else {
        PagerViewerSettings(ViewModel)
    }
}

@Composable
private fun ColumnScope.PagerViewerSettings(ViewModel: ReaderSettingsViewModel) {
    HeadingItem(ephyra.app.core.common.R.string.pager_viewer)
    val state by ViewModel.state.collectAsStateWithLifecycle()
    val onEvent = ViewModel::onEvent

    TapZonesItems(
        selected = state.navigationModePager,
        onSelect = { onEvent(ReaderSettingsEvent.SetNavigationModePager(it)) },
        invertMode = state.pagerNavInverted,
        onSelectInvertMode = { onEvent(ReaderSettingsEvent.SetPagerNavInverted(it)) },
    )

    SettingsChipRow(ephyra.app.core.common.R.string.pref_image_scale_type) {
        ReaderPreferences.ImageScaleType.mapIndexed { index, it ->
            FilterChip(
                selected = state.imageScaleType == index + 1,
                onClick = { onEvent(ReaderSettingsEvent.SetImageScaleType(index + 1)) },
                label = { Text(stringResource(it)) },
            )
        }
    }

    SettingsChipRow(ephyra.app.core.common.R.string.pref_zoom_start) {
        ReaderPreferences.ZoomStart.mapIndexed { index, it ->
            FilterChip(
                selected = state.zoomStart == index + 1,
                onClick = { onEvent(ReaderSettingsEvent.SetZoomStart(index + 1)) },
                label = { Text(stringResource(it)) },
            )
        }
    }

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_crop_borders),
        checked = state.cropBorders,
        onClick = { onEvent(ReaderSettingsEvent.SetCropBorders(!state.cropBorders)) },
    )

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_landscape_zoom),
        checked = state.landscapeZoom,
        onClick = { onEvent(ReaderSettingsEvent.SetLandscapeZoom(!state.landscapeZoom)) },
    )

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_navigate_pan),
        checked = state.navigateToPan,
        onClick = { onEvent(ReaderSettingsEvent.SetNavigateToPan(!state.navigateToPan)) },
    )

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_dual_page_split),
        checked = state.dualPageSplitPaged,
        onClick = {
            onEvent(ReaderSettingsEvent.SetDualPageRotateToFit(false))
            onEvent(ReaderSettingsEvent.SetDualPageSplitPaged(!state.dualPageSplitPaged))
        },
    )

    if (state.dualPageSplitPaged) {
        CheckboxItem(
            label = stringResource(ephyra.app.core.common.R.string.pref_dual_page_invert),
            checked = state.dualPageInvertPaged,
            onClick = { onEvent(ReaderSettingsEvent.SetDualPageInvertPaged(!state.dualPageInvertPaged)) },
        )
    }

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_page_rotate),
        checked = state.dualPageRotateToFit,
        onClick = {
            onEvent(ReaderSettingsEvent.SetDualPageSplitPaged(false))
            onEvent(ReaderSettingsEvent.SetDualPageRotateToFit(!state.dualPageRotateToFit))
        },
    )

    if (state.dualPageRotateToFit) {
        CheckboxItem(
            label = stringResource(ephyra.app.core.common.R.string.pref_page_rotate_invert),
            checked = state.dualPageRotateToFitInvert,
            onClick = { onEvent(ReaderSettingsEvent.SetDualPageRotateToFitInvert(!state.dualPageRotateToFitInvert)) },
        )
    }

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_smart_page_combine),
        checked = state.smartCombinePaged,
        onClick = { onEvent(ReaderSettingsEvent.SetSmartCombinePaged(!state.smartCombinePaged)) },
    )

    // Per-series smart-merge stub bounds (fractions of the anchor page height). Only meaningful
    // while smart combine is on; the floor is inclusive, the ceiling exclusive.
    if (state.smartCombinePaged) {
        SliderItem(
            value = state.smartMergeMinHeightPercent,
            valueRange = 0..30,
            label = stringResource(ephyra.app.core.common.R.string.pref_smart_merge_min_height),
            valueString = "${state.smartMergeMinHeightPercent}%",
            onChange = { onEvent(ReaderSettingsEvent.SetSmartMergeMinHeight(it)) },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        SliderItem(
            value = state.smartMergeMaxHeightPercent,
            valueRange = 5..30,
            label = stringResource(ephyra.app.core.common.R.string.pref_smart_merge_max_height),
            valueString = "${state.smartMergeMaxHeightPercent}%",
            onChange = { onEvent(ReaderSettingsEvent.SetSmartMergeMaxHeight(it)) },
            pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
    }
}

@Composable
private fun ColumnScope.WebtoonViewerSettings(ViewModel: ReaderSettingsViewModel) {
    val numberFormat = remember { NumberFormat.getPercentInstance() }
    val state by ViewModel.state.collectAsStateWithLifecycle()
    val onEvent = ViewModel::onEvent

    HeadingItem(ephyra.app.core.common.R.string.webtoon_viewer)

    TapZonesItems(
        selected = state.navigationModeWebtoon,
        onSelect = { onEvent(ReaderSettingsEvent.SetNavigationModeWebtoon(it)) },
        invertMode = state.webtoonNavInverted,
        onSelectInvertMode = { onEvent(ReaderSettingsEvent.SetWebtoonNavInverted(it)) },
    )

    SliderItem(
        value = state.webtoonSidePadding,
        valueRange = ReaderPreferences.let { it.WEBTOON_PADDING_MIN..it.WEBTOON_PADDING_MAX },
        label = stringResource(ephyra.app.core.common.R.string.pref_webtoon_side_padding),
        valueString = numberFormat.format(state.webtoonSidePadding / 100f),
        onChange = { onEvent(ReaderSettingsEvent.SetWebtoonSidePadding(it)) },
        pillColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_crop_borders),
        checked = state.cropBordersWebtoon,
        onClick = { onEvent(ReaderSettingsEvent.SetCropBordersWebtoon(!state.cropBordersWebtoon)) },
    )

    CheckboxItem(
        label = stringResource(ephyra.app.core.common.R.string.pref_double_tap_zoom),
        checked = state.webtoonDoubleTapZoomEnabled,
        onClick = { onEvent(ReaderSettingsEvent.SetWebtoonDoubleTapZoomEnabled(!state.webtoonDoubleTapZoomEnabled)) },
    )
}

@Composable
private fun ColumnScope.TapZonesItems(
    selected: Int,
    onSelect: (Int) -> Unit,
    invertMode: ReaderPreferences.TappingInvertMode,
    onSelectInvertMode: (ReaderPreferences.TappingInvertMode) -> Unit,
) {
    SettingsChipRow(ephyra.app.core.common.R.string.pref_viewer_nav) {
        ReaderPreferences.TapZones.mapIndexed { index, it ->
            FilterChip(
                selected = selected == index,
                onClick = { onSelect(index) },
                label = { Text(stringResource(it)) },
            )
        }
    }

    if (selected != 5) {
        SettingsChipRow(ephyra.app.core.common.R.string.pref_read_with_tapping_inverted) {
            ReaderPreferences.TappingInvertMode.entries.map {
                FilterChip(
                    selected = it == invertMode,
                    onClick = { onSelectInvertMode(it) },
                    label = { Text(stringResource(it.titleRes)) },
                )
            }
        }
    }
}
