package ephyra.feature.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ephyra.domain.reader.model.ReaderOrientation
import ephyra.domain.reader.model.ReadingMode
import ephyra.domain.reader.service.ReaderPreferences
import ephyra.feature.settings.ui.Preference
import ephyra.feature.settings.ui.SearchableSettings
import ephyra.presentation.core.i18n.pluralStringResource
import ephyra.presentation.core.i18n.stringResource
import ephyra.presentation.core.util.system.hasDisplayCutout
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableMap
import java.text.NumberFormat

object SettingsReaderScreen : SearchableSettings {

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = ephyra.app.core.common.R.string.pref_category_reader

    @Composable
    override fun getPreferences(): List<Preference> {
        val viewModel = hiltViewModel<SettingsReaderViewModel>()
        val state by viewModel.state.collectAsStateWithLifecycle()
        val onEvent = viewModel::onEvent

        return listOf(
            Preference.PreferenceItem.BasicListPreference(
                value = state.defaultReadingMode,
                entries = ReadingMode.entries.drop(1)
                    .associate { it.flagValue to stringResource(it.stringRes) }
                    .toImmutableMap(),
                title = stringResource(ephyra.app.core.common.R.string.pref_viewer_type),
                onValueChanged = { onEvent(ReaderSettingsEvent.SetDefaultReadingMode(it)) },
            ),
            Preference.PreferenceItem.BasicListPreference(
                value = state.doubleTapAnimSpeed,
                entries = persistentMapOf(
                    1 to stringResource(ephyra.app.core.common.R.string.double_tap_anim_speed_0),
                    500 to stringResource(ephyra.app.core.common.R.string.double_tap_anim_speed_normal),
                    250 to stringResource(ephyra.app.core.common.R.string.double_tap_anim_speed_fast),
                ),
                title = stringResource(ephyra.app.core.common.R.string.pref_double_tap_anim_speed),
                onValueChanged = { onEvent(ReaderSettingsEvent.SetDoubleTapAnimSpeed(it)) },
            ),
            Preference.PreferenceItem.BasicSwitchPreference(
                value = state.showReadingMode,
                title = stringResource(ephyra.app.core.common.R.string.pref_show_reading_mode),
                subtitle = stringResource(ephyra.app.core.common.R.string.pref_show_reading_mode_summary),
                onValueChanged = { onEvent(ReaderSettingsEvent.SetShowReadingMode(it)) },
            ),
            Preference.PreferenceItem.BasicSwitchPreference(
                value = state.showNavigationOverlayOnStart,
                title = stringResource(ephyra.app.core.common.R.string.pref_show_navigation_mode),
                subtitle = stringResource(ephyra.app.core.common.R.string.pref_show_navigation_mode_summary),
                onValueChanged = { onEvent(ReaderSettingsEvent.SetShowNavigationOverlayOnStart(it)) },
            ),
            Preference.PreferenceItem.BasicSwitchPreference(
                value = state.pageTransitions,
                title = stringResource(ephyra.app.core.common.R.string.pref_page_transitions),
                onValueChanged = { onEvent(ReaderSettingsEvent.SetPageTransitions(it)) },
            ),
            Preference.PreferenceItem.BasicListPreference(
                value = state.sliderNavMode,
                entries = persistentMapOf(
                    ReaderPreferences.SLIDER_NAV_INSTANT to
                        stringResource(ephyra.app.core.common.R.string.slider_nav_instant),
                    ReaderPreferences.SLIDER_NAV_SMOOTH to
                        stringResource(ephyra.app.core.common.R.string.slider_nav_smooth),
                ),
                title = stringResource(ephyra.app.core.common.R.string.pref_slider_nav_mode),
                subtitle = stringResource(ephyra.app.core.common.R.string.pref_slider_nav_mode_subtitle),
                onValueChanged = { onEvent(ReaderSettingsEvent.SetSliderNavMode(it)) },
            ),
            getDisplayGroup(state, onEvent),
            getEInkGroup(state, onEvent),
            getReadingGroup(state, onEvent),
            getPagedGroup(state, onEvent),
            getWebtoonGroup(state, onEvent),
            getNavigationGroup(state, onEvent),
            getActionsGroup(state, onEvent),
        )
    }

    @Composable
    private fun getDisplayGroup(
        state: ReaderSettingsState,
        onEvent: (ReaderSettingsEvent) -> Unit,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.pref_category_display),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.BasicListPreference(
                    value = state.defaultOrientationType,
                    entries = ReaderOrientation.entries.drop(1)
                        .associate { it.flagValue to stringResource(it.stringRes) }
                        .toImmutableMap(),
                    title = stringResource(ephyra.app.core.common.R.string.pref_rotation_type),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetDefaultOrientationType(it)) },
                ),
                Preference.PreferenceItem.BasicListPreference(
                    value = state.readerTheme,
                    entries = persistentMapOf(
                        1 to stringResource(ephyra.app.core.common.R.string.black_background),
                        2 to stringResource(ephyra.app.core.common.R.string.gray_background),
                        0 to stringResource(ephyra.app.core.common.R.string.white_background),
                        3 to stringResource(ephyra.app.core.common.R.string.automatic_background),
                    ),
                    title = stringResource(ephyra.app.core.common.R.string.pref_reader_theme),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetReaderTheme(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.fullscreen,
                    title = stringResource(ephyra.app.core.common.R.string.pref_fullscreen),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetFullscreen(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.drawUnderCutout,
                    title = stringResource(ephyra.app.core.common.R.string.pref_cutout_short),
                    enabled = LocalView.current.hasDisplayCutout() && state.fullscreen,
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetDrawUnderCutout(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.keepScreenOn,
                    title = stringResource(ephyra.app.core.common.R.string.pref_keep_screen_on),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetKeepScreenOn(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.showPageNumber,
                    title = stringResource(ephyra.app.core.common.R.string.pref_show_page_number),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetShowPageNumber(it)) },
                ),
            ),
        )
    }

    @Composable
    private fun getEInkGroup(
        state: ReaderSettingsState,
        onEvent: (ReaderSettingsEvent) -> Unit,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = "E-Ink",
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.flashOnPageChange,
                    title = stringResource(ephyra.app.core.common.R.string.pref_flash_page),
                    subtitle = stringResource(ephyra.app.core.common.R.string.pref_flash_page_summ),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetFlashOnPageChange(it)) },
                ),
                Preference.PreferenceItem.SliderPreference(
                    value = state.flashDurationMillis / ReaderPreferences.MILLI_CONVERSION,
                    valueRange = 1..15,
                    title = stringResource(ephyra.app.core.common.R.string.pref_flash_duration),
                    valueString = stringResource(
                        ephyra.app.core.common.R.string.pref_flash_duration_summary,
                        state.flashDurationMillis,
                    ),
                    enabled = state.flashOnPageChange,
                    onValueChanged = {
                        onEvent(ReaderSettingsEvent.SetFlashDurationMillis(it * ReaderPreferences.MILLI_CONVERSION))
                    },
                ),
                Preference.PreferenceItem.SliderPreference(
                    value = state.flashPageInterval,
                    valueRange = 1..10,
                    title = stringResource(ephyra.app.core.common.R.string.pref_flash_page_interval),
                    valueString = pluralStringResource(
                        ephyra.app.core.common.R.plurals.pref_pages,
                        state.flashPageInterval,
                        state.flashPageInterval,
                    ),
                    enabled = state.flashOnPageChange,
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetFlashPageInterval(it)) },
                ),
                Preference.PreferenceItem.BasicListPreference(
                    value = state.flashColor,
                    entries = persistentMapOf(
                        ReaderPreferences.FlashColor.BLACK to
                            stringResource(ephyra.app.core.common.R.string.pref_flash_style_black),
                        ReaderPreferences.FlashColor.WHITE to
                            stringResource(ephyra.app.core.common.R.string.pref_flash_style_white),
                        ReaderPreferences.FlashColor.WHITE_BLACK
                            to stringResource(ephyra.app.core.common.R.string.pref_flash_style_white_black),
                    ),
                    title = stringResource(ephyra.app.core.common.R.string.pref_flash_with),
                    enabled = state.flashOnPageChange,
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetFlashColor(it)) },
                ),
            ),
        )
    }

    @Composable
    private fun getReadingGroup(
        state: ReaderSettingsState,
        onEvent: (ReaderSettingsEvent) -> Unit,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.pref_category_reading),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.skipRead,
                    title = stringResource(ephyra.app.core.common.R.string.pref_skip_read_chapters),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetSkipRead(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.skipFiltered,
                    title = stringResource(ephyra.app.core.common.R.string.pref_skip_filtered_chapters),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetSkipFiltered(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.skipDupe,
                    title = stringResource(ephyra.app.core.common.R.string.pref_skip_dupe_chapters),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetSkipDupe(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.alwaysShowChapterTransition,
                    title = stringResource(ephyra.app.core.common.R.string.pref_always_show_chapter_transition),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetAlwaysShowChapterTransition(it)) },
                ),
            ),
        )
    }

    @Composable
    private fun getPagedGroup(
        state: ReaderSettingsState,
        onEvent: (ReaderSettingsEvent) -> Unit,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.pager_viewer),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.BasicListPreference(
                    value = state.navigationModePager,
                    entries = ReaderPreferences.TapZones
                        .mapIndexed { index, it -> index to stringResource(it) }
                        .toMap()
                        .toImmutableMap(),
                    title = stringResource(ephyra.app.core.common.R.string.pref_viewer_nav),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetNavigationModePager(it)) },
                ),
                Preference.PreferenceItem.BasicListPreference(
                    value = state.pagerNavInverted,
                    entries = persistentListOf(
                        ReaderPreferences.TappingInvertMode.NONE,
                        ReaderPreferences.TappingInvertMode.HORIZONTAL,
                        ReaderPreferences.TappingInvertMode.VERTICAL,
                        ReaderPreferences.TappingInvertMode.BOTH,
                    )
                        .associateWith { stringResource(it.titleRes) }
                        .toImmutableMap(),
                    title = stringResource(ephyra.app.core.common.R.string.pref_read_with_tapping_inverted),
                    enabled = state.navigationModePager != 5,
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetPagerNavInverted(it)) },
                ),
                Preference.PreferenceItem.BasicListPreference(
                    value = state.imageScaleType,
                    entries = ReaderPreferences.ImageScaleType
                        .mapIndexed { index, it -> index + 1 to stringResource(it) }
                        .toMap()
                        .toImmutableMap(),
                    title = stringResource(ephyra.app.core.common.R.string.pref_image_scale_type),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetImageScaleType(it)) },
                ),
                Preference.PreferenceItem.BasicListPreference(
                    value = state.zoomStart,
                    entries = ReaderPreferences.ZoomStart
                        .mapIndexed { index, it -> index + 1 to stringResource(it) }
                        .toMap()
                        .toImmutableMap(),
                    title = stringResource(ephyra.app.core.common.R.string.pref_zoom_start),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetZoomStart(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.cropBorders,
                    title = stringResource(ephyra.app.core.common.R.string.pref_crop_borders),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetCropBorders(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.landscapeZoom,
                    title = stringResource(ephyra.app.core.common.R.string.pref_landscape_zoom),
                    enabled = state.imageScaleType == 1,
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetLandscapeZoom(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.navigateToPan,
                    title = stringResource(ephyra.app.core.common.R.string.pref_navigate_pan),
                    enabled = state.navigationModePager != 5,
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetNavigateToPan(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.dualPageSplitPaged,
                    title = stringResource(ephyra.app.core.common.R.string.pref_dual_page_split),
                    onValueChanged = {
                        onEvent(ReaderSettingsEvent.SetDualPageRotateToFit(false))
                        onEvent(ReaderSettingsEvent.SetDualPageSplitPaged(it))
                    },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.dualPageInvertPaged,
                    title = stringResource(ephyra.app.core.common.R.string.pref_dual_page_invert),
                    subtitle = stringResource(ephyra.app.core.common.R.string.pref_dual_page_invert_summary),
                    enabled = state.dualPageSplitPaged,
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetDualPageInvertPaged(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.dualPageRotateToFit,
                    title = stringResource(ephyra.app.core.common.R.string.pref_page_rotate),
                    onValueChanged = {
                        onEvent(ReaderSettingsEvent.SetDualPageSplitPaged(false))
                        onEvent(ReaderSettingsEvent.SetDualPageRotateToFit(it))
                    },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.dualPageRotateToFitInvert,
                    title = stringResource(ephyra.app.core.common.R.string.pref_page_rotate_invert),
                    enabled = state.dualPageRotateToFit,
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetDualPageRotateToFitInvert(it)) },
                ),
            ),
        )
    }

    @Composable
    private fun getWebtoonGroup(
        state: ReaderSettingsState,
        onEvent: (ReaderSettingsEvent) -> Unit,
    ): Preference.PreferenceGroup {
        val numberFormat = remember { NumberFormat.getPercentInstance() }

        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.webtoon_viewer),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.BasicListPreference(
                    value = state.navigationModeWebtoon,
                    entries = ReaderPreferences.TapZones
                        .mapIndexed { index, it -> index to stringResource(it) }
                        .toMap()
                        .toImmutableMap(),
                    title = stringResource(ephyra.app.core.common.R.string.pref_viewer_nav),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetNavigationModeWebtoon(it)) },
                ),
                Preference.PreferenceItem.BasicListPreference(
                    value = state.webtoonNavInverted,
                    entries = persistentListOf(
                        ReaderPreferences.TappingInvertMode.NONE,
                        ReaderPreferences.TappingInvertMode.HORIZONTAL,
                        ReaderPreferences.TappingInvertMode.VERTICAL,
                        ReaderPreferences.TappingInvertMode.BOTH,
                    )
                        .associateWith { stringResource(it.titleRes) }
                        .toImmutableMap(),
                    title = stringResource(ephyra.app.core.common.R.string.pref_read_with_tapping_inverted),
                    enabled = state.navigationModeWebtoon != 5,
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetWebtoonNavInverted(it)) },
                ),
                Preference.PreferenceItem.SliderPreference(
                    value = state.webtoonSidePadding,
                    valueRange = ReaderPreferences.let {
                        it.WEBTOON_PADDING_MIN..it.WEBTOON_PADDING_MAX
                    },
                    title = stringResource(ephyra.app.core.common.R.string.pref_webtoon_side_padding),
                    valueString = numberFormat.format(state.webtoonSidePadding / 100f),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetWebtoonSidePadding(it)) },
                ),
                Preference.PreferenceItem.BasicListPreference(
                    value = state.readerHideThreshold,
                    entries = persistentMapOf(
                        ReaderPreferences.ReaderHideThreshold.HIGHEST to
                            stringResource(ephyra.app.core.common.R.string.pref_highest),
                        ReaderPreferences.ReaderHideThreshold.HIGH to
                            stringResource(ephyra.app.core.common.R.string.pref_high),
                        ReaderPreferences.ReaderHideThreshold.LOW to
                            stringResource(ephyra.app.core.common.R.string.pref_low),
                        ReaderPreferences.ReaderHideThreshold.LOWEST to
                            stringResource(ephyra.app.core.common.R.string.pref_lowest),
                    ),
                    title = stringResource(ephyra.app.core.common.R.string.pref_hide_threshold),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetReaderHideThreshold(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.cropBordersWebtoon,
                    title = stringResource(ephyra.app.core.common.R.string.pref_crop_borders),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetCropBordersWebtoon(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.webtoonDoubleTapZoomEnabled,
                    title = stringResource(ephyra.app.core.common.R.string.pref_double_tap_zoom),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetWebtoonDoubleTapZoomEnabled(it)) },
                ),
            ),
        )
    }

    @Composable
    private fun getNavigationGroup(
        state: ReaderSettingsState,
        onEvent: (ReaderSettingsEvent) -> Unit,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.pref_reader_navigation),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.readWithVolumeKeys,
                    title = stringResource(ephyra.app.core.common.R.string.pref_read_with_volume_keys),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetReadWithVolumeKeys(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.readWithVolumeKeysInverted,
                    title = stringResource(ephyra.app.core.common.R.string.pref_read_with_volume_keys_inverted),
                    enabled = state.readWithVolumeKeys,
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetReadWithVolumeKeysInverted(it)) },
                ),
            ),
        )
    }

    @Composable
    private fun getActionsGroup(
        state: ReaderSettingsState,
        onEvent: (ReaderSettingsEvent) -> Unit,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.pref_reader_actions),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.readWithLongTap,
                    title = stringResource(ephyra.app.core.common.R.string.pref_read_with_long_tap),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetReadWithLongTap(it)) },
                ),
                Preference.PreferenceItem.BasicSwitchPreference(
                    value = state.folderPerManga,
                    title = stringResource(ephyra.app.core.common.R.string.pref_create_folder_per_manga),
                    subtitle = stringResource(ephyra.app.core.common.R.string.pref_create_folder_per_manga_summary),
                    onValueChanged = { onEvent(ReaderSettingsEvent.SetFolderPerManga(it)) },
                ),
            ),
        )
    }
}
