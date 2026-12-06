package ephyra.feature.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import ephyra.core.common.i18n.stringResource
import ephyra.domain.source.service.SourcePreferences
import ephyra.feature.settings.ui.Preference
import ephyra.feature.settings.ui.SearchableSettings
import ephyra.presentation.core.i18n.stringResource
import ephyra.presentation.core.ui.navigation.LocalNavController
import ephyra.presentation.core.ui.navigation.ScreenRoutes
import ephyra.presentation.core.util.system.AuthenticatorUtil.authenticate
import ephyra.presentation.designsystem.util.collectAsState
import kotlinx.collections.immutable.persistentListOf

object SettingsBrowseScreen : SearchableSettings {

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = ephyra.app.core.common.R.string.label_discover

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val navController = LocalNavController.current

        val viewModel = hiltViewModel<SettingsBrowseViewModel>()

        return listOf(
            Preference.PreferenceGroup(
                title = stringResource(ephyra.app.core.common.R.string.label_sources),
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        preference = viewModel.sourcePreferences.hideInLibraryItems(),
                        title = stringResource(ephyra.app.core.common.R.string.pref_hide_in_library_items),
                    ),
                    Preference.PreferenceItem.TextPreference(
                        title = stringResource(ephyra.app.core.common.R.string.label_source_management),
                        subtitle = stringResource(ephyra.app.core.common.R.string.pref_source_management_summary),
                        onClick = {
                            navController.navigate(ScreenRoutes.SourceManagement.route)
                        },
                    ),
                ),
            ),
            Preference.PreferenceGroup(
                title = stringResource(ephyra.app.core.common.R.string.pref_category_nsfw_content),
                preferenceItems = persistentListOf(
                    Preference.PreferenceItem.SwitchPreference(
                        preference = viewModel.sourcePreferences.showNsfwSource(),
                        title = stringResource(ephyra.app.core.common.R.string.pref_show_nsfw_source),
                        subtitle = stringResource(ephyra.app.core.common.R.string.requires_app_restart),
                        onValueChanged = {
                            (context as FragmentActivity).authenticate(
                                title = context.stringResource(
                                    ephyra.app.core.common.R.string.pref_category_nsfw_content,
                                ),
                            )
                        },
                    ),
                    Preference.PreferenceItem.InfoPreference(
                        stringResource(ephyra.app.core.common.R.string.parental_controls_info),
                    ),
                ),
            ),
        )
    }
}
