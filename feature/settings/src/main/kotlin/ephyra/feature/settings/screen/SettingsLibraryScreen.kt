package ephyra.feature.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.util.fastMap
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import ephyra.core.common.util.system.ImageFormat
import ephyra.domain.category.interactor.ResetCategoryFlags
import ephyra.domain.category.model.Category
import ephyra.domain.library.service.LibraryPreferences
import ephyra.domain.library.service.LibraryPreferences.Companion.DEVICE_CHARGING
import ephyra.domain.library.service.LibraryPreferences.Companion.DEVICE_NETWORK_NOT_METERED
import ephyra.domain.library.service.LibraryPreferences.Companion.DEVICE_ONLY_ON_WIFI
import ephyra.domain.library.service.LibraryPreferences.Companion.MANGA_HAS_UNREAD
import ephyra.domain.library.service.LibraryPreferences.Companion.MANGA_NON_COMPLETED
import ephyra.domain.library.service.LibraryPreferences.Companion.MANGA_NON_READ
import ephyra.domain.library.service.LibraryPreferences.Companion.MANGA_OUTSIDE_RELEASE_PERIOD
import ephyra.domain.library.service.LibraryPreferences.Companion.MARK_DUPLICATE_CHAPTER_READ_EXISTING
import ephyra.domain.library.service.LibraryPreferences.Companion.MARK_DUPLICATE_CHAPTER_READ_NEW
import ephyra.domain.library.service.LibraryUpdateScheduler
import ephyra.feature.category.CategoryScreen
import ephyra.feature.settings.ui.Preference
import ephyra.feature.settings.ui.SearchableSettings
import ephyra.feature.settings.ui.widget.TriStateListDialog
import ephyra.presentation.core.components.visualName
import ephyra.presentation.core.i18n.pluralStringResource
import ephyra.presentation.core.i18n.stringResource
import ephyra.presentation.core.ui.navigation.LocalNavController
import ephyra.presentation.core.ui.navigation.Screen
import ephyra.presentation.core.ui.navigation.ScreenRoutes
import ephyra.presentation.designsystem.util.collectAsState
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableMap
import kotlinx.coroutines.launch

object SettingsLibraryScreen : SearchableSettings {

    @Composable
    @ReadOnlyComposable
    override fun getTitleRes() = ephyra.app.core.common.R.string.pref_category_library

    @Composable
    override fun getPreferences(): List<Preference> {
        val viewModel = hiltViewModel<SettingsLibraryViewModel>()
        val allCategories by viewModel.getCategories().collectAsStateWithLifecycle(initialValue = emptyList())
        val navController = LocalNavController.current

        return listOf(
            getCategoriesGroup(
                navController = navController,
                allCategories = allCategories,
                libraryPreferences = viewModel.libraryPreferences,
                resetCategoryFlags = viewModel.resetCategoryFlags,
            ),
            getGlobalUpdateGroup(
                allCategories = allCategories,
                libraryPreferences = viewModel.libraryPreferences,
                scheduler = viewModel.libraryUpdateScheduler,
            ),
            getCoverQualityGroup(viewModel.libraryPreferences),
            getBehaviorGroup(viewModel.libraryPreferences),
        )
    }

    @Composable
    private fun getCategoriesGroup(
        navController: NavController,
        allCategories: List<Category>,
        libraryPreferences: LibraryPreferences,
        resetCategoryFlags: ResetCategoryFlags,
    ): Preference.PreferenceGroup {
        val scope = rememberCoroutineScope()
        val userCategoriesCount = allCategories.filterNot(Category::isSystemCategory).size

        // For default category
        val ids = listOf(libraryPreferences.defaultCategory().defaultValue()) +
            allCategories.fastMap { it.id.toInt() }
        val labels = listOf(stringResource(ephyra.app.core.common.R.string.default_category_summary)) +
            allCategories.fastMap { it.visualName }

        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.categories),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(ephyra.app.core.common.R.string.action_edit_categories),
                    subtitle = pluralStringResource(
                        ephyra.app.core.common.R.plurals.num_categories,
                        count = userCategoriesCount,
                        userCategoriesCount,
                    ),
                    onClick = { navController.navigate(Screen.Category) },
                ),
                Preference.PreferenceItem.ListPreference(
                    preference = libraryPreferences.defaultCategory(),
                    entries = ids.zip(labels).toMap().toImmutableMap(),
                    title = stringResource(ephyra.app.core.common.R.string.default_category),
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.categorizedDisplaySettings(),
                    title = stringResource(ephyra.app.core.common.R.string.categorized_display_settings),
                    onValueChanged = {
                        if (!it) {
                            scope.launch {
                                resetCategoryFlags.await()
                            }
                        }
                        true
                    },
                ),
            ),
        )
    }

    @Composable
    private fun getGlobalUpdateGroup(
        allCategories: List<Category>,
        libraryPreferences: LibraryPreferences,
        scheduler: LibraryUpdateScheduler,
    ): Preference.PreferenceGroup {
        val context = LocalContext.current

        val autoUpdateIntervalPref = libraryPreferences.autoUpdateInterval()
        val autoUpdateCategoriesPref = libraryPreferences.updateCategories()
        val autoUpdateCategoriesExcludePref = libraryPreferences.updateCategoriesExclude()

        val autoUpdateInterval by autoUpdateIntervalPref.collectAsState()

        val included by autoUpdateCategoriesPref.collectAsState()
        val excluded by autoUpdateCategoriesExcludePref.collectAsState()
        var showCategoriesDialog by rememberSaveable { mutableStateOf(false) }
        if (showCategoriesDialog) {
            val categoryById = remember(allCategories) { allCategories.associateBy { it.id.toString() } }
            TriStateListDialog(
                title = stringResource(ephyra.app.core.common.R.string.categories),
                message = stringResource(ephyra.app.core.common.R.string.pref_library_update_categories_details),
                items = allCategories,
                initialChecked = included.mapNotNull { categoryById[it] },
                initialInversed = excluded.mapNotNull { categoryById[it] },
                itemLabel = { it.visualName },
                onDismissRequest = { showCategoriesDialog = false },
                onValueChanged = { newIncluded, newExcluded ->
                    autoUpdateCategoriesPref.set(newIncluded.mapTo(HashSet()) { it.id.toString() })
                    autoUpdateCategoriesExcludePref.set(newExcluded.mapTo(HashSet()) { it.id.toString() })
                    showCategoriesDialog = false
                },
            )
        }

        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.pref_category_library_update),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.ListPreference(
                    preference = autoUpdateIntervalPref,
                    entries = persistentMapOf(
                        0 to stringResource(ephyra.app.core.common.R.string.update_never),
                        12 to stringResource(ephyra.app.core.common.R.string.update_12hour),
                        24 to stringResource(ephyra.app.core.common.R.string.update_24hour),
                        48 to stringResource(ephyra.app.core.common.R.string.update_48hour),
                        72 to stringResource(ephyra.app.core.common.R.string.update_72hour),
                        168 to stringResource(ephyra.app.core.common.R.string.update_weekly),
                    ),
                    title = stringResource(ephyra.app.core.common.R.string.pref_library_update_interval),
                    onValueChanged = {
                        scheduler.setupLibraryUpdateTask()
                        true
                    },
                ),
                Preference.PreferenceItem.MultiSelectListPreference(
                    preference = libraryPreferences.autoUpdateDeviceRestrictions(),
                    entries = persistentMapOf(
                        DEVICE_ONLY_ON_WIFI to stringResource(ephyra.app.core.common.R.string.connected_to_wifi),
                        DEVICE_NETWORK_NOT_METERED to
                            stringResource(ephyra.app.core.common.R.string.network_not_metered),
                        DEVICE_CHARGING to stringResource(ephyra.app.core.common.R.string.charging),
                    ),
                    title = stringResource(ephyra.app.core.common.R.string.pref_library_update_restriction),
                    subtitle = stringResource(ephyra.app.core.common.R.string.restrictions),
                    enabled = autoUpdateInterval > 0,
                    onValueChanged = {
                        // Post to event looper to allow the preference to be updated.
                        ContextCompat.getMainExecutor(context)
                            .execute { scheduler.setupLibraryUpdateTask() }
                        true
                    },
                ),
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(ephyra.app.core.common.R.string.categories),
                    subtitle = getCategoriesLabel(
                        allCategories = allCategories,
                        included = included,
                        excluded = excluded,
                    ),
                    onClick = { showCategoriesDialog = true },
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.autoUpdateMetadata(),
                    title = stringResource(ephyra.app.core.common.R.string.pref_library_update_refresh_metadata),
                    subtitle = stringResource(
                        ephyra.app.core.common.R.string.pref_library_update_refresh_metadata_summary,
                    ),
                ),
                Preference.PreferenceItem.MultiSelectListPreference(
                    preference = libraryPreferences.autoUpdateMangaRestrictions(),
                    entries = persistentMapOf(
                        MANGA_HAS_UNREAD to
                            stringResource(ephyra.app.core.common.R.string.pref_update_only_completely_read),
                        MANGA_NON_READ to stringResource(ephyra.app.core.common.R.string.pref_update_only_started),
                        MANGA_NON_COMPLETED to
                            stringResource(ephyra.app.core.common.R.string.pref_update_only_non_completed),
                        MANGA_OUTSIDE_RELEASE_PERIOD to
                            stringResource(ephyra.app.core.common.R.string.pref_update_only_in_release_period),
                    ),
                    title = stringResource(ephyra.app.core.common.R.string.pref_library_update_smart_update),
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.newShowUpdatesCount(),
                    title = stringResource(ephyra.app.core.common.R.string.pref_library_update_show_tab_badge),
                ),
            ),
        )
    }

    @Composable
    private fun getCoverQualityGroup(
        libraryPreferences: LibraryPreferences,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.pref_image_format),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.ListPreference(
                    preference = libraryPreferences.imageFormat(),
                    entries = persistentMapOf(
                        ImageFormat.WEBP to
                            stringResource(ephyra.app.core.common.R.string.image_format_webp),
                        ImageFormat.PNG to
                            stringResource(ephyra.app.core.common.R.string.image_format_png),
                    ),
                    title = stringResource(ephyra.app.core.common.R.string.pref_image_format),
                    subtitle = stringResource(ephyra.app.core.common.R.string.pref_image_format_summary),
                ),
            ),
        )
    }

    @Composable
    private fun getBehaviorGroup(
        libraryPreferences: LibraryPreferences,
    ): Preference.PreferenceGroup {
        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.pref_behavior),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.ListPreference(
                    preference = libraryPreferences.swipeToStartAction(),
                    entries = persistentMapOf(
                        LibraryPreferences.ChapterSwipeAction.Disabled to
                            stringResource(ephyra.app.core.common.R.string.disabled),
                        LibraryPreferences.ChapterSwipeAction.ToggleBookmark to
                            stringResource(ephyra.app.core.common.R.string.action_bookmark),
                        LibraryPreferences.ChapterSwipeAction.ToggleRead to
                            stringResource(ephyra.app.core.common.R.string.action_mark_as_read),
                        LibraryPreferences.ChapterSwipeAction.Download to
                            stringResource(ephyra.app.core.common.R.string.action_download),
                    ),
                    title = stringResource(ephyra.app.core.common.R.string.pref_chapter_swipe_start),
                ),
                Preference.PreferenceItem.ListPreference(
                    preference = libraryPreferences.swipeToEndAction(),
                    entries = persistentMapOf(
                        LibraryPreferences.ChapterSwipeAction.Disabled to
                            stringResource(ephyra.app.core.common.R.string.disabled),
                        LibraryPreferences.ChapterSwipeAction.ToggleBookmark to
                            stringResource(ephyra.app.core.common.R.string.action_bookmark),
                        LibraryPreferences.ChapterSwipeAction.ToggleRead to
                            stringResource(ephyra.app.core.common.R.string.action_mark_as_read),
                        LibraryPreferences.ChapterSwipeAction.Download to
                            stringResource(ephyra.app.core.common.R.string.action_download),
                    ),
                    title = stringResource(ephyra.app.core.common.R.string.pref_chapter_swipe_end),
                ),
                Preference.PreferenceItem.MultiSelectListPreference(
                    preference = libraryPreferences.markDuplicateReadChapterAsRead(),
                    entries = persistentMapOf(
                        MARK_DUPLICATE_CHAPTER_READ_EXISTING to
                            stringResource(
                                ephyra.app.core.common.R.string.pref_mark_duplicate_read_chapter_read_existing,
                            ),
                        MARK_DUPLICATE_CHAPTER_READ_NEW to
                            stringResource(ephyra.app.core.common.R.string.pref_mark_duplicate_read_chapter_read_new),
                    ),
                    title = stringResource(ephyra.app.core.common.R.string.pref_mark_duplicate_read_chapter_read),
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.hideMissingChapters(),
                    title = stringResource(ephyra.app.core.common.R.string.pref_hide_missing_chapter_indicators),
                ),
            ),
        )
    }
}
