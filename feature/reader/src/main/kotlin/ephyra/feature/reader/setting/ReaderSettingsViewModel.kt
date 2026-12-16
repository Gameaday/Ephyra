package ephyra.feature.reader.setting

import ephyra.domain.reader.model.ReaderOrientation
import ephyra.domain.reader.model.ReadingMode
import ephyra.domain.reader.service.ReaderPreferences
import ephyra.feature.reader.ReaderViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * State-down, event-up presenter for the in-reader settings sheet.
 *
 * The pages read [state] and dispatch [ReaderSettingsEvent]s; they never receive the writable
 * [ReaderPreferences]. Per-series reading mode/orientation stay on the [onChangeReadingMode] /
 * [onChangeOrientation] callbacks (they are manga state, not preferences).
 */
class ReaderSettingsViewModel(
    private val scope: CoroutineScope,
    readerState: StateFlow<ReaderViewModel.State>,
    val onChangeReadingMode: (ReadingMode) -> Unit,
    val onChangeOrientation: (ReaderOrientation) -> Unit,
    private val preferences: ReaderPreferences,
) {

    val viewerFlow = readerState
        .map { it.viewer }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Lazily, null)

    val mangaFlow = readerState
        .map { it.manga }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Lazily, null)

    private val _state = MutableStateFlow(
        ReaderSettingsState(
            navigationModePager = preferences.navigationModePager().getSync(),
            pagerNavInverted = preferences.pagerNavInverted().getSync(),
            imageScaleType = preferences.imageScaleType().getSync(),
            zoomStart = preferences.zoomStart().getSync(),
            cropBorders = preferences.cropBorders().getSync(),
            landscapeZoom = preferences.landscapeZoom().getSync(),
            navigateToPan = preferences.navigateToPan().getSync(),
            dualPageSplitPaged = preferences.dualPageSplitPaged().getSync(),
            dualPageInvertPaged = preferences.dualPageInvertPaged().getSync(),
            dualPageRotateToFit = preferences.dualPageRotateToFit().getSync(),
            dualPageRotateToFitInvert = preferences.dualPageRotateToFitInvert().getSync(),
            smartCombinePaged = preferences.smartCombinePaged().getSync(),
            navigationModeWebtoon = preferences.navigationModeWebtoon().getSync(),
            webtoonNavInverted = preferences.webtoonNavInverted().getSync(),
            webtoonSidePadding = preferences.webtoonSidePadding().getSync(),
            cropBordersWebtoon = preferences.cropBordersWebtoon().getSync(),
            webtoonDoubleTapZoomEnabled = preferences.webtoonDoubleTapZoomEnabled().getSync(),
            readerTheme = preferences.readerTheme().getSync(),
            showPageNumber = preferences.showPageNumber().getSync(),
            fullscreen = preferences.fullscreen().getSync(),
            drawUnderCutout = preferences.drawUnderCutout().getSync(),
            keepScreenOn = preferences.keepScreenOn().getSync(),
            readWithLongTap = preferences.readWithLongTap().getSync(),
            alwaysShowChapterTransition = preferences.alwaysShowChapterTransition().getSync(),
            pageTransitions = preferences.pageTransitions().getSync(),
            sliderNavMode = preferences.sliderNavMode().getSync(),
            showSeekBarPreview = preferences.showSeekBarPreview().getSync(),
            flashOnPageChange = preferences.flashOnPageChange().getSync(),
            flashDurationMillis = preferences.flashDurationMillis().getSync(),
            flashPageInterval = preferences.flashPageInterval().getSync(),
            flashColor = preferences.flashColor().getSync(),
            customBrightness = preferences.customBrightness().getSync(),
            customBrightnessValue = preferences.customBrightnessValue().getSync(),
            colorFilter = preferences.colorFilter().getSync(),
            colorFilterValue = preferences.colorFilterValue().getSync(),
            colorFilterMode = preferences.colorFilterMode().getSync(),
            grayscale = preferences.grayscale().getSync(),
            invertedColors = preferences.invertedColors().getSync(),
            smartMergeMinHeightPercent = (preferences.smartMergeMinHeightFraction(null) * 100).toInt(),
            smartMergeMaxHeightPercent = (preferences.smartMergeMaxHeightFraction(null) * 100).toInt(),
        ),
    )
    val state: StateFlow<ReaderSettingsState> = _state.asStateFlow()

    init {
        preferences.navigationModePager().changes()
            .onEach { _state.update { s -> s.copy(navigationModePager = it) } }.launchIn(scope)
        preferences.pagerNavInverted().changes()
            .onEach { _state.update { s -> s.copy(pagerNavInverted = it) } }.launchIn(scope)
        preferences.imageScaleType().changes()
            .onEach { _state.update { s -> s.copy(imageScaleType = it) } }.launchIn(scope)
        preferences.zoomStart().changes()
            .onEach { _state.update { s -> s.copy(zoomStart = it) } }.launchIn(scope)
        preferences.cropBorders().changes()
            .onEach { _state.update { s -> s.copy(cropBorders = it) } }.launchIn(scope)
        preferences.landscapeZoom().changes()
            .onEach { _state.update { s -> s.copy(landscapeZoom = it) } }.launchIn(scope)
        preferences.navigateToPan().changes()
            .onEach { _state.update { s -> s.copy(navigateToPan = it) } }.launchIn(scope)
        preferences.dualPageSplitPaged().changes()
            .onEach { _state.update { s -> s.copy(dualPageSplitPaged = it) } }.launchIn(scope)
        preferences.dualPageInvertPaged().changes()
            .onEach { _state.update { s -> s.copy(dualPageInvertPaged = it) } }.launchIn(scope)
        preferences.dualPageRotateToFit().changes()
            .onEach { _state.update { s -> s.copy(dualPageRotateToFit = it) } }.launchIn(scope)
        preferences.dualPageRotateToFitInvert().changes()
            .onEach { _state.update { s -> s.copy(dualPageRotateToFitInvert = it) } }.launchIn(scope)
        preferences.smartCombinePaged().changes()
            .onEach { _state.update { s -> s.copy(smartCombinePaged = it) } }.launchIn(scope)
        preferences.navigationModeWebtoon().changes()
            .onEach { _state.update { s -> s.copy(navigationModeWebtoon = it) } }.launchIn(scope)
        preferences.webtoonNavInverted().changes()
            .onEach { _state.update { s -> s.copy(webtoonNavInverted = it) } }.launchIn(scope)
        preferences.webtoonSidePadding().changes()
            .onEach { _state.update { s -> s.copy(webtoonSidePadding = it) } }.launchIn(scope)
        preferences.cropBordersWebtoon().changes()
            .onEach { _state.update { s -> s.copy(cropBordersWebtoon = it) } }.launchIn(scope)
        preferences.webtoonDoubleTapZoomEnabled().changes()
            .onEach { _state.update { s -> s.copy(webtoonDoubleTapZoomEnabled = it) } }.launchIn(scope)
        preferences.readerTheme().changes()
            .onEach { _state.update { s -> s.copy(readerTheme = it) } }.launchIn(scope)
        preferences.showPageNumber().changes()
            .onEach { _state.update { s -> s.copy(showPageNumber = it) } }.launchIn(scope)
        preferences.fullscreen().changes()
            .onEach { _state.update { s -> s.copy(fullscreen = it) } }.launchIn(scope)
        preferences.drawUnderCutout().changes()
            .onEach { _state.update { s -> s.copy(drawUnderCutout = it) } }.launchIn(scope)
        preferences.keepScreenOn().changes()
            .onEach { _state.update { s -> s.copy(keepScreenOn = it) } }.launchIn(scope)
        preferences.readWithLongTap().changes()
            .onEach { _state.update { s -> s.copy(readWithLongTap = it) } }.launchIn(scope)
        preferences.alwaysShowChapterTransition().changes()
            .onEach { _state.update { s -> s.copy(alwaysShowChapterTransition = it) } }.launchIn(scope)
        preferences.pageTransitions().changes()
            .onEach { _state.update { s -> s.copy(pageTransitions = it) } }.launchIn(scope)
        preferences.sliderNavMode().changes()
            .onEach { _state.update { s -> s.copy(sliderNavMode = it) } }.launchIn(scope)
        preferences.showSeekBarPreview().changes()
            .onEach { _state.update { s -> s.copy(showSeekBarPreview = it) } }.launchIn(scope)
        preferences.flashOnPageChange().changes()
            .onEach { _state.update { s -> s.copy(flashOnPageChange = it) } }.launchIn(scope)
        preferences.flashDurationMillis().changes()
            .onEach { _state.update { s -> s.copy(flashDurationMillis = it) } }.launchIn(scope)
        preferences.flashPageInterval().changes()
            .onEach { _state.update { s -> s.copy(flashPageInterval = it) } }.launchIn(scope)
        preferences.flashColor().changes()
            .onEach { _state.update { s -> s.copy(flashColor = it) } }.launchIn(scope)
        preferences.customBrightness().changes()
            .onEach { _state.update { s -> s.copy(customBrightness = it) } }.launchIn(scope)
        preferences.customBrightnessValue().changes()
            .onEach { _state.update { s -> s.copy(customBrightnessValue = it) } }.launchIn(scope)
        preferences.colorFilter().changes()
            .onEach { _state.update { s -> s.copy(colorFilter = it) } }.launchIn(scope)
        preferences.colorFilterValue().changes()
            .onEach { _state.update { s -> s.copy(colorFilterValue = it) } }.launchIn(scope)
        preferences.colorFilterMode().changes()
            .onEach { _state.update { s -> s.copy(colorFilterMode = it) } }.launchIn(scope)
        preferences.grayscale().changes()
            .onEach { _state.update { s -> s.copy(grayscale = it) } }.launchIn(scope)
        preferences.invertedColors().changes()
            .onEach { _state.update { s -> s.copy(invertedColors = it) } }.launchIn(scope)
        // The smart-merge stub bounds are per-series: re-read them whenever the current manga resolves.
        mangaFlow.onEach { manga ->
            val mangaId = manga?.id
            _state.update { s ->
                s.copy(
                    smartMergeMinHeightPercent = (preferences.smartMergeMinHeightFraction(mangaId) * 100).toInt(),
                    smartMergeMaxHeightPercent = (preferences.smartMergeMaxHeightFraction(mangaId) * 100).toInt(),
                )
            }
        }.launchIn(scope)
    }

    fun onEvent(event: ReaderSettingsEvent) {
        when (event) {
            is ReaderSettingsEvent.SetNavigationModePager -> preferences.navigationModePager().set(event.value)
            is ReaderSettingsEvent.SetPagerNavInverted -> preferences.pagerNavInverted().set(event.value)
            is ReaderSettingsEvent.SetImageScaleType -> preferences.imageScaleType().set(event.value)
            is ReaderSettingsEvent.SetZoomStart -> preferences.zoomStart().set(event.value)
            is ReaderSettingsEvent.SetCropBorders -> preferences.cropBorders().set(event.value)
            is ReaderSettingsEvent.SetLandscapeZoom -> preferences.landscapeZoom().set(event.value)
            is ReaderSettingsEvent.SetNavigateToPan -> preferences.navigateToPan().set(event.value)
            is ReaderSettingsEvent.SetDualPageSplitPaged -> preferences.dualPageSplitPaged().set(event.value)
            is ReaderSettingsEvent.SetDualPageInvertPaged -> preferences.dualPageInvertPaged().set(event.value)
            is ReaderSettingsEvent.SetDualPageRotateToFit -> preferences.dualPageRotateToFit().set(event.value)
            is ReaderSettingsEvent.SetDualPageRotateToFitInvert -> preferences.dualPageRotateToFitInvert().set(
                event.value,
            )
            is ReaderSettingsEvent.SetSmartCombinePaged -> preferences.smartCombinePaged().set(event.value)
            is ReaderSettingsEvent.SetNavigationModeWebtoon -> preferences.navigationModeWebtoon().set(event.value)
            is ReaderSettingsEvent.SetWebtoonNavInverted -> preferences.webtoonNavInverted().set(event.value)
            is ReaderSettingsEvent.SetWebtoonSidePadding -> preferences.webtoonSidePadding().set(event.value)
            is ReaderSettingsEvent.SetCropBordersWebtoon -> preferences.cropBordersWebtoon().set(event.value)
            is ReaderSettingsEvent.SetWebtoonDoubleTapZoomEnabled -> preferences.webtoonDoubleTapZoomEnabled().set(
                event.value,
            )
            is ReaderSettingsEvent.SetReaderTheme -> preferences.readerTheme().set(event.value)
            is ReaderSettingsEvent.SetShowPageNumber -> preferences.showPageNumber().set(event.value)
            is ReaderSettingsEvent.SetFullscreen -> preferences.fullscreen().set(event.value)
            is ReaderSettingsEvent.SetDrawUnderCutout -> preferences.drawUnderCutout().set(event.value)
            is ReaderSettingsEvent.SetKeepScreenOn -> preferences.keepScreenOn().set(event.value)
            is ReaderSettingsEvent.SetReadWithLongTap -> preferences.readWithLongTap().set(event.value)
            is ReaderSettingsEvent.SetAlwaysShowChapterTransition -> preferences.alwaysShowChapterTransition().set(
                event.value,
            )
            is ReaderSettingsEvent.SetPageTransitions -> preferences.pageTransitions().set(event.value)
            is ReaderSettingsEvent.SetSliderNavMode -> preferences.sliderNavMode().set(event.value)
            is ReaderSettingsEvent.SetShowSeekBarPreview -> preferences.showSeekBarPreview().set(event.value)
            is ReaderSettingsEvent.SetFlashOnPageChange -> preferences.flashOnPageChange().set(event.value)
            is ReaderSettingsEvent.SetFlashDurationMillis -> preferences.flashDurationMillis().set(event.value)
            is ReaderSettingsEvent.SetFlashPageInterval -> preferences.flashPageInterval().set(event.value)
            is ReaderSettingsEvent.SetFlashColor -> preferences.flashColor().set(event.value)
            is ReaderSettingsEvent.SetCustomBrightness -> preferences.customBrightness().set(event.value)
            is ReaderSettingsEvent.SetCustomBrightnessValue -> preferences.customBrightnessValue().set(event.value)
            is ReaderSettingsEvent.SetColorFilter -> preferences.colorFilter().set(event.value)
            is ReaderSettingsEvent.SetColorFilterValue -> preferences.colorFilterValue().set(event.value)
            is ReaderSettingsEvent.SetColorFilterMode -> preferences.colorFilterMode().set(event.value)
            is ReaderSettingsEvent.SetGrayscale -> preferences.grayscale().set(event.value)
            is ReaderSettingsEvent.SetInvertedColors -> preferences.invertedColors().set(event.value)
            is ReaderSettingsEvent.SetSmartMergeBounds -> {
                // The sheet VM owns the min <= max invariant: RangeSlider cannot emit an
                // inverted pair, but the event is public API and the merge policy fail-closes
                // on an inverted range — merging would silently stop — so sort, don't trust.
                val minPercent = minOf(event.minPercent, event.maxPercent)
                val maxPercent = maxOf(event.minPercent, event.maxPercent)
                val mangaId = mangaFlow.value?.id
                preferences.setSmartMergeMinHeightFraction(mangaId, minPercent / 100f)
                preferences.setSmartMergeMaxHeightFraction(mangaId, maxPercent / 100f)
                _state.update { s ->
                    s.copy(
                        smartMergeMinHeightPercent = minPercent,
                        smartMergeMaxHeightPercent = maxPercent,
                    )
                }
            }
        }
    }
}

/** Immutable snapshot of every preference the in-reader settings sheet renders. */
data class ReaderSettingsState(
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
    val smartCombinePaged: Boolean,
    val navigationModeWebtoon: Int,
    val webtoonNavInverted: ReaderPreferences.TappingInvertMode,
    val webtoonSidePadding: Int,
    val cropBordersWebtoon: Boolean,
    val webtoonDoubleTapZoomEnabled: Boolean,
    val readerTheme: Int,
    val showPageNumber: Boolean,
    val fullscreen: Boolean,
    val drawUnderCutout: Boolean,
    val keepScreenOn: Boolean,
    val readWithLongTap: Boolean,
    val alwaysShowChapterTransition: Boolean,
    val pageTransitions: Boolean,
    val sliderNavMode: Int,
    val showSeekBarPreview: Boolean,
    val flashOnPageChange: Boolean,
    val flashDurationMillis: Int,
    val flashPageInterval: Int,
    val flashColor: ReaderPreferences.FlashColor,
    val customBrightness: Boolean,
    val customBrightnessValue: Int,
    val colorFilter: Boolean,
    val colorFilterValue: Int,
    val colorFilterMode: Int,
    val grayscale: Boolean,
    val invertedColors: Boolean,
    val smartMergeMinHeightPercent: Int,
    val smartMergeMaxHeightPercent: Int,
)

/** Events that mutate reader preferences; handled by [ReaderSettingsViewModel.onEvent]. */
sealed interface ReaderSettingsEvent {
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
    data class SetSmartCombinePaged(val value: Boolean) : ReaderSettingsEvent
    data class SetNavigationModeWebtoon(val value: Int) : ReaderSettingsEvent
    data class SetWebtoonNavInverted(val value: ReaderPreferences.TappingInvertMode) : ReaderSettingsEvent
    data class SetWebtoonSidePadding(val value: Int) : ReaderSettingsEvent
    data class SetCropBordersWebtoon(val value: Boolean) : ReaderSettingsEvent
    data class SetWebtoonDoubleTapZoomEnabled(val value: Boolean) : ReaderSettingsEvent
    data class SetReaderTheme(val value: Int) : ReaderSettingsEvent
    data class SetShowPageNumber(val value: Boolean) : ReaderSettingsEvent
    data class SetFullscreen(val value: Boolean) : ReaderSettingsEvent
    data class SetDrawUnderCutout(val value: Boolean) : ReaderSettingsEvent
    data class SetKeepScreenOn(val value: Boolean) : ReaderSettingsEvent
    data class SetReadWithLongTap(val value: Boolean) : ReaderSettingsEvent
    data class SetAlwaysShowChapterTransition(val value: Boolean) : ReaderSettingsEvent
    data class SetPageTransitions(val value: Boolean) : ReaderSettingsEvent
    data class SetSliderNavMode(val value: Int) : ReaderSettingsEvent
    data class SetShowSeekBarPreview(val value: Boolean) : ReaderSettingsEvent
    data class SetFlashOnPageChange(val value: Boolean) : ReaderSettingsEvent
    data class SetFlashDurationMillis(val value: Int) : ReaderSettingsEvent
    data class SetFlashPageInterval(val value: Int) : ReaderSettingsEvent
    data class SetFlashColor(val value: ReaderPreferences.FlashColor) : ReaderSettingsEvent
    data class SetCustomBrightness(val value: Boolean) : ReaderSettingsEvent
    data class SetCustomBrightnessValue(val value: Int) : ReaderSettingsEvent
    data class SetColorFilter(val value: Boolean) : ReaderSettingsEvent
    data class SetColorFilterValue(val value: Int) : ReaderSettingsEvent
    data class SetColorFilterMode(val value: Int) : ReaderSettingsEvent
    data class SetGrayscale(val value: Boolean) : ReaderSettingsEvent
    data class SetInvertedColors(val value: Boolean) : ReaderSettingsEvent
    data class SetSmartMergeBounds(val minPercent: Int, val maxPercent: Int) : ReaderSettingsEvent
}
