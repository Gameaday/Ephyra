package ephyra.domain.reader.service

import ephyra.core.common.preference.Preference
import ephyra.core.common.preference.PreferenceStore
import ephyra.core.common.preference.getEnum
import ephyra.domain.reader.model.ReaderOrientation
import ephyra.domain.reader.model.ReadingMode
import ephyra.domain.reader.pager.SmartMergePolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

class ReaderPreferences(
    private val preferenceStore: PreferenceStore,
) {

    // region General

    fun pageTransitions() = preferenceStore.getBoolean("pref_enable_transitions_key", true)

    fun sliderNavMode() = preferenceStore.getInt("pref_slider_nav_mode", SLIDER_NAV_SMOOTH)

    /**
     * Whether dragging the seek bar shows a preview of the page under the thumb.
     *
     * Off by default: a preview decodes an image while the user is dragging, and the cost is only
     * worth paying for someone who asked for it.
     */
    fun showSeekBarPreview() = preferenceStore.getBoolean("pref_show_seek_bar_preview", false)

    fun flashOnPageChange() = preferenceStore.getBoolean("pref_reader_flash", false)

    fun flashDurationMillis() = preferenceStore.getInt("pref_reader_flash_duration", MILLI_CONVERSION)

    fun flashPageInterval() = preferenceStore.getInt("pref_reader_flash_interval", 1)

    fun flashColor() = preferenceStore.getEnum("pref_reader_flash_mode", FlashColor.BLACK)

    fun doubleTapAnimSpeed() = preferenceStore.getInt("pref_double_tap_anim_speed", 500)

    fun showPageNumber() = preferenceStore.getBoolean("pref_show_page_number_key", true)

    fun showReadingMode() = preferenceStore.getBoolean("pref_show_reading_mode", true)

    fun fullscreen() = preferenceStore.getBoolean("fullscreen", true)

    fun drawUnderCutout() = preferenceStore.getBoolean("cutout_short", true)

    fun keepScreenOn() = preferenceStore.getBoolean("pref_keep_screen_on_key", false)

    fun defaultReadingMode() = preferenceStore.getInt(
        "pref_default_reading_mode_key",
        ReadingMode.RIGHT_TO_LEFT.flagValue,
    )

    fun defaultOrientationType() = preferenceStore.getInt(
        "pref_default_orientation_type_key",
        ReaderOrientation.FREE.flagValue,
    )

    fun webtoonDoubleTapZoomEnabled() = preferenceStore.getBoolean("pref_enable_double_tap_zoom_webtoon", true)

    fun imageScaleType() = preferenceStore.getInt("pref_image_scale_type_key", 1)

    fun zoomStart() = preferenceStore.getInt("pref_zoom_start_key", 1)

    fun readerTheme() = preferenceStore.getInt("pref_reader_theme_key", 1)

    fun alwaysShowChapterTransition() = preferenceStore.getBoolean("always_show_chapter_transition", true)

    fun cropBorders() = preferenceStore.getBoolean("crop_borders", false)

    fun navigateToPan() = preferenceStore.getBoolean("navigate_pan", true)

    fun landscapeZoom() = preferenceStore.getBoolean("landscape_zoom", true)

    fun cropBordersWebtoon() = preferenceStore.getBoolean("crop_borders_webtoon", false)

    fun webtoonSidePadding() = preferenceStore.getInt("webtoon_side_padding", WEBTOON_PADDING_MIN)

    fun readerHideThreshold() = preferenceStore.getEnum("reader_hide_threshold", ReaderHideThreshold.LOW)

    fun folderPerManga() = preferenceStore.getBoolean("create_folder_per_manga", false)

    fun skipRead() = preferenceStore.getBoolean("skip_read", false)

    fun skipFiltered() = preferenceStore.getBoolean("skip_filtered", true)

    fun skipDupe() = preferenceStore.getBoolean("skip_dupe", false)

    fun webtoonDisableZoomOut() = preferenceStore.getBoolean("webtoon_disable_zoom_out", false)

    // region Smart Merge (per-series configuration)

    // The key shape has one owner: these accessors — readers, writers and the change observer
    // below all resolve the same keys, so a rename or a fallback change cannot drift.
    private fun smartMergeMinHeightPreference(mangaId: Long? = null): Preference<Float> =
        preferenceStore.getFloat(
            mangaId?.let { "smart_merge_min_height_$it" } ?: "smart_merge_min_height_default",
            SmartMergePolicy.DEFAULT_MIN_HEIGHT_FRACTION,
        )

    private fun smartMergeMaxHeightPreference(mangaId: Long? = null): Preference<Float> =
        preferenceStore.getFloat(
            mangaId?.let { "smart_merge_max_height_$it" } ?: "smart_merge_max_height_default",
            SmartMergePolicy.DEFAULT_MAX_HEIGHT_FRACTION,
        )

    /**
     * Per-series stub floor for smart merge (inclusive), as a fraction of the reference page's
     * height. The default is [SmartMergePolicy.DEFAULT_MIN_HEIGHT_FRACTION] — 0 % since the
     * 2026-11-09 owner directive: even a 1 px filler strip is a stub and must merge. The bounds
     * live in [SmartMergePolicy] (the one owner; `ImageUtil` and `Downloader` no longer carry
     * their own copies). The reader re-runs its merge pass over the open chapter whenever
     * these change — see [smartMergeBoundsChanges].
     */
    fun smartMergeMinHeightFraction(mangaId: Long? = null): Float =
        smartMergeMinHeightPreference(mangaId).getSync()

    /** Sets the per-series (or default, when [mangaId] is null) stub floor, inclusive. */
    fun setSmartMergeMinHeightFraction(mangaId: Long?, value: Float) {
        smartMergeMinHeightPreference(mangaId).set(value)
    }

    /**
     * Per-series stub ceiling for smart merge (exclusive). The default is
     * [SmartMergePolicy.DEFAULT_MAX_HEIGHT_FRACTION]: a page at or above 35 % of the reference
     * height is real content and is never absorbed. The user can raise it up to 100 % per series.
     * See [smartMergeMinHeightFraction] for the single-owner note.
     */
    fun smartMergeMaxHeightFraction(mangaId: Long? = null): Float =
        smartMergeMaxHeightPreference(mangaId).getSync()

    /** Sets the per-series (or default, when [mangaId] is null) stub ceiling, exclusive. */
    fun setSmartMergeMaxHeightFraction(mangaId: Long?, value: Float) {
        smartMergeMaxHeightPreference(mangaId).set(value)
    }

    /**
     * Emits whenever a preference that can move the EFFECTIVE stub bounds of [mangaId]'s
     * chapters changes: the per-series keys when a series is named, and always the default
     * keys — a series whose per-series key was never written falls back to the default value,
     * so a default change moves its effective bounds too. Each source skips its initial
     * snapshot: collectors re-scan an open chapter, they do not want a scan for the value
     * they just read. Values are deliberately not carried — any emission means "re-read the
     * bounds and re-run the merge pass over the open chapter".
     */
    fun smartMergeBoundsChanges(mangaId: Long?): Flow<Unit> {
        val sources = mutableListOf(
            smartMergeMinHeightPreference().changes().drop(1),
            smartMergeMaxHeightPreference().changes().drop(1),
        )
        if (mangaId != null) {
            sources += smartMergeMinHeightPreference(mangaId).changes().drop(1)
            sources += smartMergeMaxHeightPreference(mangaId).changes().drop(1)
        }
        return merge(*sources.toTypedArray()).map { }
    }
    // endregion

    // endregion

    // region Split two page spread

    fun dualPageSplitPaged() = preferenceStore.getBoolean("pref_dual_page_split", false)

    fun dualPageInvertPaged() = preferenceStore.getBoolean("pref_dual_page_invert", false)

    fun dualPageSplitWebtoon() = preferenceStore.getBoolean("pref_dual_page_split_webtoon", false)

    fun dualPageInvertWebtoon() = preferenceStore.getBoolean("pref_dual_page_invert_webtoon", false)

    fun dualPageRotateToFit() = preferenceStore.getBoolean("pref_dual_page_rotate", false)

    fun dualPageRotateToFitInvert() = preferenceStore.getBoolean("pref_dual_page_rotate_invert", false)

    fun dualPageRotateToFitWebtoon() = preferenceStore.getBoolean("pref_dual_page_rotate_webtoon", false)

    fun dualPageRotateToFitInvertWebtoon() = preferenceStore.getBoolean("pref_dual_page_rotate_invert_webtoon", false)

    fun smartCombinePaged() = preferenceStore.getBoolean("pref_smart_combine_paged", false)

    // endregion

    // region Color filter

    fun customBrightness() = preferenceStore.getBoolean("pref_custom_brightness_key", false)

    fun customBrightnessValue() = preferenceStore.getInt("custom_brightness_value", 0)

    fun colorFilter() = preferenceStore.getBoolean("pref_color_filter_key", false)

    fun colorFilterValue() = preferenceStore.getInt("color_filter_value", 0)

    fun colorFilterMode() = preferenceStore.getInt("color_filter_mode", 0)

    fun grayscale() = preferenceStore.getBoolean("pref_grayscale", false)

    fun invertedColors() = preferenceStore.getBoolean("pref_inverted_colors", false)

    fun trueColor() = preferenceStore.getBoolean("pref_true_color", false)

    // endregion

    // region Controls

    fun readWithLongTap() = preferenceStore.getBoolean("reader_long_tap", true)

    fun readWithVolumeKeys() = preferenceStore.getBoolean("reader_volume_keys", false)

    fun readWithVolumeKeysInverted() = preferenceStore.getBoolean("reader_volume_keys_inverted", false)

    fun navigationModePager() = preferenceStore.getInt("reader_navigation_mode_pager", 0)

    fun navigationModeWebtoon() = preferenceStore.getInt("reader_navigation_mode_webtoon", 0)

    fun pagerNavInverted() = preferenceStore.getEnum("reader_tapping_inverted", TappingInvertMode.NONE)

    fun webtoonNavInverted() = preferenceStore.getEnum("reader_tapping_inverted_webtoon", TappingInvertMode.NONE)

    fun showNavigationOverlayNewUser() = preferenceStore.getBoolean("reader_navigation_overlay_new_user", true)

    fun showNavigationOverlayOnStart() = preferenceStore.getBoolean("reader_navigation_overlay_on_start", false)

    // endregion

    // region E-Book / Novel Reader

    fun bookReaderLastChapter(bookUrl: String) = preferenceStore.getInt(
        "book_last_chapter_${bookUrl.hashCode()}",
        0,
    )

    fun bookReaderLastScroll(bookUrl: String) = preferenceStore.getInt(
        "book_last_scroll_${bookUrl.hashCode()}",
        0,
    )

    fun bookReaderFontSize() = preferenceStore.getFloat("book_reader_font_size", 18f)

    fun bookReaderIsSerif() = preferenceStore.getBoolean("book_reader_is_serif", true)

    fun bookReaderIsPaginated() = preferenceStore.getBoolean("book_reader_is_paginated", false)

    // endregion

    enum class FlashColor {
        BLACK,
        WHITE,
        WHITE_BLACK,
    }

    enum class TappingInvertMode(
        val titleRes: Int,
        val shouldInvertHorizontal: Boolean = false,
        val shouldInvertVertical: Boolean = false,
    ) {
        NONE(ephyra.app.core.common.R.string.tapping_inverted_none),
        HORIZONTAL(ephyra.app.core.common.R.string.tapping_inverted_horizontal, shouldInvertHorizontal = true),
        VERTICAL(ephyra.app.core.common.R.string.tapping_inverted_vertical, shouldInvertVertical = true),
        BOTH(
            ephyra.app.core.common.R.string.tapping_inverted_both,
            shouldInvertHorizontal = true,
            shouldInvertVertical = true,
        ),
    }

    enum class ReaderHideThreshold(val threshold: Int) {
        HIGHEST(5),
        HIGH(13),
        LOW(31),
        LOWEST(47),
    }

    companion object {
        /** Reader background theme: plain white canvas. */
        const val THEME_WHITE = 0

        /** Reader background theme: plain black canvas (default). */
        const val THEME_BLACK = 1

        /** Reader background theme: plain gray canvas. */
        const val THEME_GRAY = 2

        /**
         * Reader background theme: the canvas is tinted from the border pixels of the page
         * currently on screen, so the surround blends into the artwork.
         */
        const val THEME_AUTOMATIC = 3

        const val WEBTOON_PADDING_MIN = 0
        const val WEBTOON_PADDING_MAX = 25

        const val MILLI_CONVERSION = 100

        /** Slider navigation mode: instant jump (no animation). */
        const val SLIDER_NAV_INSTANT = 0

        /** Slider navigation mode: smooth scroll (ViewPager default animation). */
        const val SLIDER_NAV_SMOOTH = 1

        val TapZones = listOf(
            ephyra.app.core.common.R.string.label_default,
            ephyra.app.core.common.R.string.l_nav,
            ephyra.app.core.common.R.string.kindlish_nav,
            ephyra.app.core.common.R.string.edge_nav,
            ephyra.app.core.common.R.string.right_and_left_nav,
            ephyra.app.core.common.R.string.disabled_nav,
        )

        val ImageScaleType = listOf(
            ephyra.app.core.common.R.string.scale_type_fit_screen,
            ephyra.app.core.common.R.string.scale_type_stretch,
            ephyra.app.core.common.R.string.scale_type_fit_width,
            ephyra.app.core.common.R.string.scale_type_fit_height,
            ephyra.app.core.common.R.string.scale_type_original_size,
            ephyra.app.core.common.R.string.scale_type_smart_fit,
        )

        val ZoomStart = listOf(
            ephyra.app.core.common.R.string.zoom_start_automatic,
            ephyra.app.core.common.R.string.zoom_start_left,
            ephyra.app.core.common.R.string.zoom_start_right,
            ephyra.app.core.common.R.string.zoom_start_center,
        )

        val ColorFilterMode = listOf(
            Pair(ephyra.app.core.common.R.string.label_default, 0),
            Pair(ephyra.app.core.common.R.string.filter_mode_multiply, 1),
            Pair(ephyra.app.core.common.R.string.filter_mode_screen, 2),
            Pair(ephyra.app.core.common.R.string.filter_mode_overlay, 3),
            Pair(ephyra.app.core.common.R.string.filter_mode_lighten, 4),
            Pair(ephyra.app.core.common.R.string.filter_mode_darken, 5),
        )
    }
}
