package ephyra.feature.settings.screen

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import ephyra.domain.reader.service.ReaderPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import javax.inject.Inject

/**
 * State-down, event-up presenter for the reader settings screen.
 *
 * The UI reads [state] and dispatches [ReaderSettingsEvent]s; it never receives a writable
 * [ReaderPreferences] handle. Each preference change is persisted here and reflected back into
 * state, so the screen is a pure render of state.
 */
@HiltViewModel
class SettingsReaderViewModel @Inject constructor(
    private val readerPreferences: ReaderPreferences,
) : ViewModel() {

    private val _state = MutableStateFlow(
        ReaderSettingsState(
            defaultReadingMode = readerPreferences.defaultReadingMode().getSync(),
            doubleTapAnimSpeed = readerPreferences.doubleTapAnimSpeed().getSync(),
            showReadingMode = readerPreferences.showReadingMode().getSync(),
            showNavigationOverlayOnStart = readerPreferences.showNavigationOverlayOnStart().getSync(),
            pageTransitions = readerPreferences.pageTransitions().getSync(),
            sliderNavMode = readerPreferences.sliderNavMode().getSync(),
            defaultOrientationType = readerPreferences.defaultOrientationType().getSync(),
            readerTheme = readerPreferences.readerTheme().getSync(),
            fullscreen = readerPreferences.fullscreen().getSync(),
            drawUnderCutout = readerPreferences.drawUnderCutout().getSync(),
            keepScreenOn = readerPreferences.keepScreenOn().getSync(),
            showPageNumber = readerPreferences.showPageNumber().getSync(),
            flashOnPageChange = readerPreferences.flashOnPageChange().getSync(),
            flashDurationMillis = readerPreferences.flashDurationMillis().getSync(),
            flashPageInterval = readerPreferences.flashPageInterval().getSync(),
            flashColor = readerPreferences.flashColor().getSync(),
            skipRead = readerPreferences.skipRead().getSync(),
            skipFiltered = readerPreferences.skipFiltered().getSync(),
            skipDupe = readerPreferences.skipDupe().getSync(),
            alwaysShowChapterTransition = readerPreferences.alwaysShowChapterTransition().getSync(),
            navigationModePager = readerPreferences.navigationModePager().getSync(),
            pagerNavInverted = readerPreferences.pagerNavInverted().getSync(),
            imageScaleType = readerPreferences.imageScaleType().getSync(),
            zoomStart = readerPreferences.zoomStart().getSync(),
            cropBorders = readerPreferences.cropBorders().getSync(),
            landscapeZoom = readerPreferences.landscapeZoom().getSync(),
            navigateToPan = readerPreferences.navigateToPan().getSync(),
            dualPageSplitPaged = readerPreferences.dualPageSplitPaged().getSync(),
            dualPageInvertPaged = readerPreferences.dualPageInvertPaged().getSync(),
            dualPageRotateToFit = readerPreferences.dualPageRotateToFit().getSync(),
            dualPageRotateToFitInvert = readerPreferences.dualPageRotateToFitInvert().getSync(),
            navigationModeWebtoon = readerPreferences.navigationModeWebtoon().getSync(),
            webtoonNavInverted = readerPreferences.webtoonNavInverted().getSync(),
            webtoonSidePadding = readerPreferences.webtoonSidePadding().getSync(),
            readerHideThreshold = readerPreferences.readerHideThreshold().getSync(),
            cropBordersWebtoon = readerPreferences.cropBordersWebtoon().getSync(),
            webtoonDoubleTapZoomEnabled = readerPreferences.webtoonDoubleTapZoomEnabled().getSync(),
            readWithVolumeKeys = readerPreferences.readWithVolumeKeys().getSync(),
            readWithVolumeKeysInverted = readerPreferences.readWithVolumeKeysInverted().getSync(),
            readWithLongTap = readerPreferences.readWithLongTap().getSync(),
            folderPerManga = readerPreferences.folderPerManga().getSync(),
        ),
    )
    val state: StateFlow<ReaderSettingsState> = _state.asStateFlow()

    init {
        readerPreferences.defaultReadingMode().changes()
            .onEach { _state.update { s -> s.copy(defaultReadingMode = it) } }.launchIn(viewModelScope)
        readerPreferences.doubleTapAnimSpeed().changes()
            .onEach { _state.update { s -> s.copy(doubleTapAnimSpeed = it) } }.launchIn(viewModelScope)
        readerPreferences.showReadingMode().changes()
            .onEach { _state.update { s -> s.copy(showReadingMode = it) } }.launchIn(viewModelScope)
        readerPreferences.showNavigationOverlayOnStart().changes()
            .onEach { _state.update { s -> s.copy(showNavigationOverlayOnStart = it) } }.launchIn(viewModelScope)
        readerPreferences.pageTransitions().changes()
            .onEach { _state.update { s -> s.copy(pageTransitions = it) } }.launchIn(viewModelScope)
        readerPreferences.sliderNavMode().changes()
            .onEach { _state.update { s -> s.copy(sliderNavMode = it) } }.launchIn(viewModelScope)
        readerPreferences.defaultOrientationType().changes()
            .onEach { _state.update { s -> s.copy(defaultOrientationType = it) } }.launchIn(viewModelScope)
        readerPreferences.readerTheme().changes()
            .onEach { _state.update { s -> s.copy(readerTheme = it) } }.launchIn(viewModelScope)
        readerPreferences.fullscreen().changes()
            .onEach { _state.update { s -> s.copy(fullscreen = it) } }.launchIn(viewModelScope)
        readerPreferences.drawUnderCutout().changes()
            .onEach { _state.update { s -> s.copy(drawUnderCutout = it) } }.launchIn(viewModelScope)
        readerPreferences.keepScreenOn().changes()
            .onEach { _state.update { s -> s.copy(keepScreenOn = it) } }.launchIn(viewModelScope)
        readerPreferences.showPageNumber().changes()
            .onEach { _state.update { s -> s.copy(showPageNumber = it) } }.launchIn(viewModelScope)
        readerPreferences.flashOnPageChange().changes()
            .onEach { _state.update { s -> s.copy(flashOnPageChange = it) } }.launchIn(viewModelScope)
        readerPreferences.flashDurationMillis().changes()
            .onEach { _state.update { s -> s.copy(flashDurationMillis = it) } }.launchIn(viewModelScope)
        readerPreferences.flashPageInterval().changes()
            .onEach { _state.update { s -> s.copy(flashPageInterval = it) } }.launchIn(viewModelScope)
        readerPreferences.flashColor().changes()
            .onEach { _state.update { s -> s.copy(flashColor = it) } }.launchIn(viewModelScope)
        readerPreferences.skipRead().changes()
            .onEach { _state.update { s -> s.copy(skipRead = it) } }.launchIn(viewModelScope)
        readerPreferences.skipFiltered().changes()
            .onEach { _state.update { s -> s.copy(skipFiltered = it) } }.launchIn(viewModelScope)
        readerPreferences.skipDupe().changes()
            .onEach { _state.update { s -> s.copy(skipDupe = it) } }.launchIn(viewModelScope)
        readerPreferences.alwaysShowChapterTransition().changes()
            .onEach { _state.update { s -> s.copy(alwaysShowChapterTransition = it) } }.launchIn(viewModelScope)
        readerPreferences.navigationModePager().changes()
            .onEach { _state.update { s -> s.copy(navigationModePager = it) } }.launchIn(viewModelScope)
        readerPreferences.pagerNavInverted().changes()
            .onEach { _state.update { s -> s.copy(pagerNavInverted = it) } }.launchIn(viewModelScope)
        readerPreferences.imageScaleType().changes()
            .onEach { _state.update { s -> s.copy(imageScaleType = it) } }.launchIn(viewModelScope)
        readerPreferences.zoomStart().changes()
            .onEach { _state.update { s -> s.copy(zoomStart = it) } }.launchIn(viewModelScope)
        readerPreferences.cropBorders().changes()
            .onEach { _state.update { s -> s.copy(cropBorders = it) } }.launchIn(viewModelScope)
        readerPreferences.landscapeZoom().changes()
            .onEach { _state.update { s -> s.copy(landscapeZoom = it) } }.launchIn(viewModelScope)
        readerPreferences.navigateToPan().changes()
            .onEach { _state.update { s -> s.copy(navigateToPan = it) } }.launchIn(viewModelScope)
        readerPreferences.dualPageSplitPaged().changes()
            .onEach { _state.update { s -> s.copy(dualPageSplitPaged = it) } }.launchIn(viewModelScope)
        readerPreferences.dualPageInvertPaged().changes()
            .onEach { _state.update { s -> s.copy(dualPageInvertPaged = it) } }.launchIn(viewModelScope)
        readerPreferences.dualPageRotateToFit().changes()
            .onEach { _state.update { s -> s.copy(dualPageRotateToFit = it) } }.launchIn(viewModelScope)
        readerPreferences.dualPageRotateToFitInvert().changes()
            .onEach { _state.update { s -> s.copy(dualPageRotateToFitInvert = it) } }.launchIn(viewModelScope)
        readerPreferences.navigationModeWebtoon().changes()
            .onEach { _state.update { s -> s.copy(navigationModeWebtoon = it) } }.launchIn(viewModelScope)
        readerPreferences.webtoonNavInverted().changes()
            .onEach { _state.update { s -> s.copy(webtoonNavInverted = it) } }.launchIn(viewModelScope)
        readerPreferences.webtoonSidePadding().changes()
            .onEach { _state.update { s -> s.copy(webtoonSidePadding = it) } }.launchIn(viewModelScope)
        readerPreferences.readerHideThreshold().changes()
            .onEach { _state.update { s -> s.copy(readerHideThreshold = it) } }.launchIn(viewModelScope)
        readerPreferences.cropBordersWebtoon().changes()
            .onEach { _state.update { s -> s.copy(cropBordersWebtoon = it) } }.launchIn(viewModelScope)
        readerPreferences.webtoonDoubleTapZoomEnabled().changes()
            .onEach { _state.update { s -> s.copy(webtoonDoubleTapZoomEnabled = it) } }.launchIn(viewModelScope)
        readerPreferences.readWithVolumeKeys().changes()
            .onEach { _state.update { s -> s.copy(readWithVolumeKeys = it) } }.launchIn(viewModelScope)
        readerPreferences.readWithVolumeKeysInverted().changes()
            .onEach { _state.update { s -> s.copy(readWithVolumeKeysInverted = it) } }.launchIn(viewModelScope)
        readerPreferences.readWithLongTap().changes()
            .onEach { _state.update { s -> s.copy(readWithLongTap = it) } }.launchIn(viewModelScope)
        readerPreferences.folderPerManga().changes()
            .onEach { _state.update { s -> s.copy(folderPerManga = it) } }.launchIn(viewModelScope)
    }

    fun onEvent(event: ReaderSettingsEvent) {
        when (event) {
            is ReaderSettingsEvent.SetDefaultReadingMode -> readerPreferences.defaultReadingMode().set(event.value)
            is ReaderSettingsEvent.SetDoubleTapAnimSpeed -> readerPreferences.doubleTapAnimSpeed().set(event.value)
            is ReaderSettingsEvent.SetShowReadingMode -> readerPreferences.showReadingMode().set(event.value)
            is ReaderSettingsEvent.SetShowNavigationOverlayOnStart ->
                readerPreferences.showNavigationOverlayOnStart().set(event.value)
            is ReaderSettingsEvent.SetPageTransitions -> readerPreferences.pageTransitions().set(event.value)
            is ReaderSettingsEvent.SetSliderNavMode -> readerPreferences.sliderNavMode().set(event.value)
            is ReaderSettingsEvent.SetDefaultOrientationType -> readerPreferences.defaultOrientationType().set(
                event.value,
            )
            is ReaderSettingsEvent.SetReaderTheme -> readerPreferences.readerTheme().set(event.value)
            is ReaderSettingsEvent.SetFullscreen -> readerPreferences.fullscreen().set(event.value)
            is ReaderSettingsEvent.SetDrawUnderCutout -> readerPreferences.drawUnderCutout().set(event.value)
            is ReaderSettingsEvent.SetKeepScreenOn -> readerPreferences.keepScreenOn().set(event.value)
            is ReaderSettingsEvent.SetShowPageNumber -> readerPreferences.showPageNumber().set(event.value)
            is ReaderSettingsEvent.SetFlashOnPageChange -> readerPreferences.flashOnPageChange().set(event.value)
            is ReaderSettingsEvent.SetFlashDurationMillis -> readerPreferences.flashDurationMillis().set(event.value)
            is ReaderSettingsEvent.SetFlashPageInterval -> readerPreferences.flashPageInterval().set(event.value)
            is ReaderSettingsEvent.SetFlashColor -> readerPreferences.flashColor().set(event.value)
            is ReaderSettingsEvent.SetSkipRead -> readerPreferences.skipRead().set(event.value)
            is ReaderSettingsEvent.SetSkipFiltered -> readerPreferences.skipFiltered().set(event.value)
            is ReaderSettingsEvent.SetSkipDupe -> readerPreferences.skipDupe().set(event.value)
            is ReaderSettingsEvent.SetAlwaysShowChapterTransition ->
                readerPreferences.alwaysShowChapterTransition().set(event.value)
            is ReaderSettingsEvent.SetNavigationModePager -> readerPreferences.navigationModePager().set(event.value)
            is ReaderSettingsEvent.SetPagerNavInverted -> readerPreferences.pagerNavInverted().set(event.value)
            is ReaderSettingsEvent.SetImageScaleType -> readerPreferences.imageScaleType().set(event.value)
            is ReaderSettingsEvent.SetZoomStart -> readerPreferences.zoomStart().set(event.value)
            is ReaderSettingsEvent.SetCropBorders -> readerPreferences.cropBorders().set(event.value)
            is ReaderSettingsEvent.SetLandscapeZoom -> readerPreferences.landscapeZoom().set(event.value)
            is ReaderSettingsEvent.SetNavigateToPan -> readerPreferences.navigateToPan().set(event.value)
            is ReaderSettingsEvent.SetDualPageSplitPaged -> readerPreferences.dualPageSplitPaged().set(event.value)
            is ReaderSettingsEvent.SetDualPageInvertPaged -> readerPreferences.dualPageInvertPaged().set(event.value)
            is ReaderSettingsEvent.SetDualPageRotateToFit -> readerPreferences.dualPageRotateToFit().set(event.value)
            is ReaderSettingsEvent.SetDualPageRotateToFitInvert ->
                readerPreferences.dualPageRotateToFitInvert().set(event.value)
            is ReaderSettingsEvent.SetNavigationModeWebtoon -> readerPreferences.navigationModeWebtoon().set(
                event.value,
            )
            is ReaderSettingsEvent.SetWebtoonNavInverted -> readerPreferences.webtoonNavInverted().set(event.value)
            is ReaderSettingsEvent.SetWebtoonSidePadding -> readerPreferences.webtoonSidePadding().set(event.value)
            is ReaderSettingsEvent.SetReaderHideThreshold -> readerPreferences.readerHideThreshold().set(event.value)
            is ReaderSettingsEvent.SetCropBordersWebtoon -> readerPreferences.cropBordersWebtoon().set(event.value)
            is ReaderSettingsEvent.SetWebtoonDoubleTapZoomEnabled ->
                readerPreferences.webtoonDoubleTapZoomEnabled().set(event.value)
            is ReaderSettingsEvent.SetReadWithVolumeKeys -> readerPreferences.readWithVolumeKeys().set(event.value)
            is ReaderSettingsEvent.SetReadWithVolumeKeysInverted ->
                readerPreferences.readWithVolumeKeysInverted().set(event.value)
            is ReaderSettingsEvent.SetReadWithLongTap -> readerPreferences.readWithLongTap().set(event.value)
            is ReaderSettingsEvent.SetFolderPerManga -> readerPreferences.folderPerManga().set(event.value)
        }
    }
}

/** Immutable snapshot of every reader preference the settings screen renders. */
data class ReaderSettingsState(
    val defaultReadingMode: Int,
    val doubleTapAnimSpeed: Int,
    val showReadingMode: Boolean,
    val showNavigationOverlayOnStart: Boolean,
    val pageTransitions: Boolean,
    val sliderNavMode: Int,
    val defaultOrientationType: Int,
    val readerTheme: Int,
    val fullscreen: Boolean,
    val drawUnderCutout: Boolean,
    val keepScreenOn: Boolean,
    val showPageNumber: Boolean,
    val flashOnPageChange: Boolean,
    val flashDurationMillis: Int,
    val flashPageInterval: Int,
    val flashColor: ReaderPreferences.FlashColor,
    val skipRead: Boolean,
    val skipFiltered: Boolean,
    val skipDupe: Boolean,
    val alwaysShowChapterTransition: Boolean,
    val navigationModePager: Int,
    val pagerNavInverted: ReaderPreferences.TappingInvertMode,
    val imageScaleType: Int,
    val zoomStart: Int,
    val cropBorders: Boolean,
    val landscapeZoom: Boolean,
    val navigateToPan: Boolean,
    val dualPageSplitPaged: Boolean,
    val dualPageInvertPaged: Boolean,
    val dualPageRotateToFit: Boolean,
    val dualPageRotateToFitInvert: Boolean,
    val navigationModeWebtoon: Int,
    val webtoonNavInverted: ReaderPreferences.TappingInvertMode,
    val webtoonSidePadding: Int,
    val readerHideThreshold: ReaderPreferences.ReaderHideThreshold,
    val cropBordersWebtoon: Boolean,
    val webtoonDoubleTapZoomEnabled: Boolean,
    val readWithVolumeKeys: Boolean,
    val readWithVolumeKeysInverted: Boolean,
    val readWithLongTap: Boolean,
    val folderPerManga: Boolean,
)

/** Events that mutate reader preferences; handled by [SettingsReaderViewModel.onEvent]. */
sealed interface ReaderSettingsEvent {
    data class SetDefaultReadingMode(val value: Int) : ReaderSettingsEvent
    data class SetDoubleTapAnimSpeed(val value: Int) : ReaderSettingsEvent
    data class SetShowReadingMode(val value: Boolean) : ReaderSettingsEvent
    data class SetShowNavigationOverlayOnStart(val value: Boolean) : ReaderSettingsEvent
    data class SetPageTransitions(val value: Boolean) : ReaderSettingsEvent
    data class SetSliderNavMode(val value: Int) : ReaderSettingsEvent
    data class SetDefaultOrientationType(val value: Int) : ReaderSettingsEvent
    data class SetReaderTheme(val value: Int) : ReaderSettingsEvent
    data class SetFullscreen(val value: Boolean) : ReaderSettingsEvent
    data class SetDrawUnderCutout(val value: Boolean) : ReaderSettingsEvent
    data class SetKeepScreenOn(val value: Boolean) : ReaderSettingsEvent
    data class SetShowPageNumber(val value: Boolean) : ReaderSettingsEvent
    data class SetFlashOnPageChange(val value: Boolean) : ReaderSettingsEvent
    data class SetFlashDurationMillis(val value: Int) : ReaderSettingsEvent
    data class SetFlashPageInterval(val value: Int) : ReaderSettingsEvent
    data class SetFlashColor(val value: ReaderPreferences.FlashColor) : ReaderSettingsEvent
    data class SetSkipRead(val value: Boolean) : ReaderSettingsEvent
    data class SetSkipFiltered(val value: Boolean) : ReaderSettingsEvent
    data class SetSkipDupe(val value: Boolean) : ReaderSettingsEvent
    data class SetAlwaysShowChapterTransition(val value: Boolean) : ReaderSettingsEvent
    data class SetNavigationModePager(val value: Int) : ReaderSettingsEvent
    data class SetPagerNavInverted(val value: ReaderPreferences.TappingInvertMode) : ReaderSettingsEvent
    data class SetImageScaleType(val value: Int) : ReaderSettingsEvent
    data class SetZoomStart(val value: Int) : ReaderSettingsEvent
    data class SetCropBorders(val value: Boolean) : ReaderSettingsEvent
    data class SetLandscapeZoom(val value: Boolean) : ReaderSettingsEvent
    data class SetNavigateToPan(val value: Boolean) : ReaderSettingsEvent
    data class SetDualPageSplitPaged(val value: Boolean) : ReaderSettingsEvent
    data class SetDualPageInvertPaged(val value: Boolean) : ReaderSettingsEvent
    data class SetDualPageRotateToFit(val value: Boolean) : ReaderSettingsEvent
    data class SetDualPageRotateToFitInvert(val value: Boolean) : ReaderSettingsEvent
    data class SetNavigationModeWebtoon(val value: Int) : ReaderSettingsEvent
    data class SetWebtoonNavInverted(val value: ReaderPreferences.TappingInvertMode) : ReaderSettingsEvent
    data class SetWebtoonSidePadding(val value: Int) : ReaderSettingsEvent
    data class SetReaderHideThreshold(val value: ReaderPreferences.ReaderHideThreshold) : ReaderSettingsEvent
    data class SetCropBordersWebtoon(val value: Boolean) : ReaderSettingsEvent
    data class SetWebtoonDoubleTapZoomEnabled(val value: Boolean) : ReaderSettingsEvent
    data class SetReadWithVolumeKeys(val value: Boolean) : ReaderSettingsEvent
    data class SetReadWithVolumeKeysInverted(val value: Boolean) : ReaderSettingsEvent
    data class SetReadWithLongTap(val value: Boolean) : ReaderSettingsEvent
    data class SetFolderPerManga(val value: Boolean) : ReaderSettingsEvent
}
