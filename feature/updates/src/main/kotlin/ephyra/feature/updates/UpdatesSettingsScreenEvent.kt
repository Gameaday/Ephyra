package ephyra.feature.updates

sealed interface UpdatesSettingsScreenEvent {
    data class ToggleFilter(val filter: UpdatesFilter) : UpdatesSettingsScreenEvent
    data object ToggleExcludedScanlators : UpdatesSettingsScreenEvent
}

/** The updates filters the dialog can toggle, without exposing a writable preference. */
enum class UpdatesFilter {
    DOWNLOADED,
    UNREAD,
    STARTED,
    BOOKMARKED,
}
