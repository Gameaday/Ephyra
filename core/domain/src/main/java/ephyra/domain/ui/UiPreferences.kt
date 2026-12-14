package ephyra.domain.ui

import ephyra.core.common.preference.PreferenceStore
import ephyra.core.common.preference.getEnum
import ephyra.domain.ui.model.AppTheme
import ephyra.domain.ui.model.TabletUiMode
import ephyra.domain.ui.model.ThemeMode
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * UI-related preferences. Domain-pure: no Android framework dependencies.
 *
 * The [isDynamicColorAvailable] flag must be provided from the data layer
 * (e.g., set via constructor or preference migration) since it requires
 * Android API checks that are not available in the pure domain module.
 */
class UiPreferences(
    private val preferenceStore: PreferenceStore,
    private val isDynamicColorAvailable: Boolean = false,
) {

    fun themeMode() = preferenceStore.getEnum("pref_theme_mode_key", ThemeMode.SYSTEM)

    fun appTheme() = preferenceStore.getEnum(
        "pref_app_theme",
        // Ephyra is the brand default on every device. The capability check is kept (rather
        // than a bare AppTheme.EPHYRA) so per-capability theming can diverge here later
        // without re-wiring the preference or the data-layer flag.
        if (isDynamicColorAvailable) AppTheme.EPHYRA else AppTheme.EPHYRA,
    )

    fun themeDarkAmoled() = preferenceStore.getBoolean("pref_theme_dark_amoled_key", false)

    fun relativeTime() = preferenceStore.getBoolean("relative_time_v2", true)

    /**
     * Whether the user asked this app to reduce its own motion.
     *
     * Separate from the system animator scale on purpose: the OS setting is a floor (reduced motion
     * is always honoured), but a user who finds *this app's* transitions unpleasant should not have
     * to disable animation for every app on the device. The two are merged by
     * `effectiveReducedMotion` rather than one overwriting the other.
     */
    fun reduceMotion() = preferenceStore.getBoolean("pref_reduce_motion", false)

    fun dateFormat() = preferenceStore.getString("app_date_format", "")

    fun tabletUiMode() = preferenceStore.getEnum("tablet_ui_mode", TabletUiMode.AUTOMATIC)

    fun imagesInDescription() = preferenceStore.getBoolean("pref_render_images_description", true)

    companion object {
        fun dateFormat(format: String): DateTimeFormatter = when (format) {
            "" -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
            else -> DateTimeFormatter.ofPattern(format, Locale.getDefault())
        }
    }
}
