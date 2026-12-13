package ephyra.feature.library

import ephyra.domain.category.model.Category
import ephyra.domain.library.model.LibraryDisplayMode
import ephyra.domain.library.model.LibrarySort

sealed interface LibrarySettingsScreenEvent {
    data class ToggleFilter(val filter: LibraryFilter) : LibrarySettingsScreenEvent
    data class ToggleTracker(val id: Int) : LibrarySettingsScreenEvent
    data class ToggleBadge(val badge: LibraryBadge) : LibrarySettingsScreenEvent
    data class SetColumns(val value: Int, val landscape: Boolean) : LibrarySettingsScreenEvent
    data class SetDisplayMode(val mode: LibraryDisplayMode) : LibrarySettingsScreenEvent
    data class SetSort(
        val category: Category?,
        val mode: LibrarySort.Type,
        val direction: LibrarySort.Direction,
    ) : LibrarySettingsScreenEvent
}

/** The library filters the settings dialog can toggle, without exposing a writable preference. */
enum class LibraryFilter {
    DOWNLOADED,
    UNREAD,
    STARTED,
    BOOKMARKED,
    COMPLETED,
    SOURCE_HEALTH_DEAD,
    CONTENT_TYPE_MANGA,
    INTERVAL_CUSTOM,
}

/** The library overlay/tab badges the settings dialog can toggle. */
enum class LibraryBadge {
    DOWNLOAD,
    UNREAD,
    LOCAL,
    LANGUAGE,
    CONTINUE_READING,
    CATEGORY_TABS,
    CATEGORY_ITEM_COUNT,
}
