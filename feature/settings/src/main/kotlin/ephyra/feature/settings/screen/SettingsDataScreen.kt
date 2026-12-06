package ephyra.feature.settings.screen

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MultiChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.hippo.unifile.UniFile
import ephyra.core.common.i18n.stringResource
import ephyra.core.common.storage.displayablePath
import ephyra.core.common.util.lang.launchNonCancellable
import ephyra.core.common.util.storage.BackupStaging
import ephyra.core.common.util.system.DeviceUtil
import ephyra.core.common.util.system.logcat
import ephyra.domain.backup.service.BackupPreferences
import ephyra.domain.backup.service.BackupScheduler
import ephyra.domain.backup.service.RestoreScheduler
import ephyra.domain.chapter.service.ChapterCache
import ephyra.domain.export.LibraryExporter
import ephyra.domain.library.service.LibraryPreferences
import ephyra.domain.manga.interactor.GetFavorites
import ephyra.domain.manga.model.Manga
import ephyra.domain.storage.service.StoragePreferences
import ephyra.feature.settings.screen.data.StorageInfo
import ephyra.feature.settings.ui.Preference
import ephyra.feature.settings.ui.SearchableSettings
import ephyra.feature.settings.ui.widget.BasePreferenceWidget
import ephyra.feature.settings.ui.widget.PrefsHorizontalPadding
import ephyra.presentation.core.components.material.TextButton
import ephyra.presentation.core.i18n.stringResource
import ephyra.presentation.core.ui.navigation.LocalNavController
import ephyra.presentation.core.ui.navigation.ScreenRoutes
import ephyra.presentation.core.util.relativeTimeSpanString
import ephyra.presentation.core.util.system.toast
import ephyra.presentation.designsystem.util.collectAsState
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority

object SettingsDataScreen : SearchableSettings {

    val restorePreferenceKeyString = ephyra.app.core.common.R.string.label_backup
    const val HELP_URL = "https://ephyra.app/docs/faq/storage"

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = ephyra.app.core.common.R.string.label_data_storage

    @Composable
    override fun RowScope.AppBarAction() {
        val uriHandler = LocalUriHandler.current
        IconButton(onClick = { uriHandler.openUri(HELP_URL) }) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.HelpOutline,
                contentDescription = stringResource(ephyra.app.core.common.R.string.tracking_guide),
            )
        }
    }

    @Composable
    override fun getPreferences(): List<Preference> {
        val viewModel = hiltViewModel<SettingsDataViewModel>()
        val navController = LocalNavController.current

        return persistentListOf(
            getStorageLocationPref(storagePreferences = viewModel.storagePreferences),
            Preference.PreferenceItem.InfoPreference(
                stringResource(ephyra.app.core.common.R.string.pref_storage_location_info),
            ),

            getBackupAndRestoreGroup(
                backupPreferences = viewModel.backupPreferences,
                backupScheduler = viewModel.backupScheduler,
                restoreScheduler = viewModel.restoreScheduler,
                navController = navController,
            ),
            getDataGroup(
                libraryPreferences = viewModel.libraryPreferences,
                chapterCache = viewModel.chapterCache,
            ),
            getExportGroup(getFavorites = viewModel.getFavorites, libraryExporter = viewModel.libraryExporter),
        )
    }

    @Composable
    fun storageLocationPicker(
        storageDirPref: ephyra.core.common.preference.Preference<String>,
    ): ManagedActivityResultLauncher<Uri?, Uri?> {
        val context = LocalContext.current

        return rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocumentTree(),
        ) { uri ->
            if (uri != null) {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION

                // For some reason InkBook devices do not implement the SAF properly. Persistable URI grants do not
                // work. However, simply retrieving the URI and using it works fine for these devices. Access is not
                // revoked after the app is closed or the device is restarted.
                // This also holds for some Samsung devices. Thus, we simply execute inside of a try-catch block and
                // ignore the exception if it is thrown.
                try {
                    context.contentResolver.takePersistableUriPermission(uri, flags)
                } catch (e: SecurityException) {
                    logcat(LogPriority.ERROR, e)
                    context.toast(ephyra.app.core.common.R.string.file_picker_uri_permission_unsupported)
                }

                UniFile.fromUri(context, uri)?.let {
                    storageDirPref.set(it.uri.toString())
                }
            }
        }
    }

    @Composable
    fun storageLocationText(
        storageDirPref: ephyra.core.common.preference.Preference<String>,
    ): String {
        val context = LocalContext.current
        val storageDir by storageDirPref.collectAsState()

        if (storageDir == storageDirPref.defaultValue()) {
            return stringResource(ephyra.app.core.common.R.string.no_location_set)
        }

        return remember(storageDir) {
            val file = UniFile.fromUri(context, storageDir.toUri())
            file?.displayablePath
        } ?: stringResource(ephyra.app.core.common.R.string.invalid_location, storageDir)
    }

    @Composable
    private fun getStorageLocationPref(
        storagePreferences: StoragePreferences,
    ): Preference.PreferenceItem.TextPreference {
        val context = LocalContext.current
        val pickStorageLocation = storageLocationPicker(storagePreferences.baseStorageDirectory())

        return Preference.PreferenceItem.TextPreference(
            title = stringResource(ephyra.app.core.common.R.string.pref_storage_location),
            subtitle = storageLocationText(storagePreferences.baseStorageDirectory()),
            onClick = {
                try {
                    pickStorageLocation.launch(null)
                } catch (e: ActivityNotFoundException) {
                    context.toast(ephyra.app.core.common.R.string.file_picker_error)
                }
            },
        )
    }

    @Composable
    private fun getBackupAndRestoreGroup(
        backupPreferences: BackupPreferences,
        backupScheduler: BackupScheduler,
        restoreScheduler: RestoreScheduler,
        navController: NavController,
    ): Preference.PreferenceGroup {
        val context = LocalContext.current

        val lastAutoBackup by backupPreferences.lastAutoBackupTimestamp().collectAsState()

        val scope = rememberCoroutineScope()

        val chooseBackup = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) {
                context.toast(ephyra.app.core.common.R.string.file_null_uri_error)
                return@rememberLauncherForActivityResult
            }

            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            try {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Failed to take persistable URI permission for backup file" }
            }

            scope.launch(Dispatchers.IO) {
                try {
                    val stagedUri = BackupStaging.stageBackupFile(context, uri)
                    withContext(Dispatchers.Main) {
                        navController.navigate(ScreenRoutes.RestoreBackup.createRoute(stagedUri.toString()))
                    }
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failed to stage backup file: $uri" }
                    withContext(Dispatchers.Main) {
                        context.toast(ephyra.app.core.common.R.string.invalid_backup_file_error)
                    }
                }
            }
        }

        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.label_backup),
            preferenceItems = persistentListOf(
                // Manual actions
                Preference.PreferenceItem.CustomPreference(
                    title = stringResource(restorePreferenceKeyString),
                ) {
                    BasePreferenceWidget(
                        subcomponent = {
                            MultiChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(intrinsicSize = IntrinsicSize.Min)
                                    .padding(horizontal = PrefsHorizontalPadding),
                            ) {
                                SegmentedButton(
                                    modifier = Modifier.fillMaxHeight(),
                                    checked = false,
                                    onCheckedChange = { navController.navigate(ScreenRoutes.CreateBackup.route) },
                                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                                ) {
                                    Text(stringResource(ephyra.app.core.common.R.string.pref_create_backup))
                                }
                                SegmentedButton(
                                    modifier = Modifier.fillMaxHeight(),
                                    checked = false,
                                    onCheckedChange = {
                                        if (!restoreScheduler.isRestoreRunning()) {
                                            if (DeviceUtil.isMiui && DeviceUtil.isMiuiOptimizationDisabled()) {
                                                context.toast(ephyra.app.core.common.R.string.restore_miui_warning)
                                            }

                                            chooseBackup.launch(arrayOf("*/*"))
                                        } else {
                                            context.toast(ephyra.app.core.common.R.string.restore_in_progress)
                                        }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                                ) {
                                    Text(stringResource(ephyra.app.core.common.R.string.pref_restore_backup))
                                }
                            }
                        },
                    )
                },

                // Automatic backups
                Preference.PreferenceItem.ListPreference(
                    preference = backupPreferences.backupInterval(),
                    entries = persistentMapOf(
                        0 to stringResource(ephyra.app.core.common.R.string.off),
                        6 to stringResource(ephyra.app.core.common.R.string.update_6hour),
                        12 to stringResource(ephyra.app.core.common.R.string.update_12hour),
                        24 to stringResource(ephyra.app.core.common.R.string.update_24hour),
                        48 to stringResource(ephyra.app.core.common.R.string.update_48hour),
                        168 to stringResource(ephyra.app.core.common.R.string.update_weekly),
                    ),
                    title = stringResource(ephyra.app.core.common.R.string.pref_backup_interval),
                    onValueChanged = {
                        backupScheduler.setupBackupTask(it)
                        true
                    },
                ),
                Preference.PreferenceItem.InfoPreference(
                    stringResource(ephyra.app.core.common.R.string.backup_info) + "\n\n" +
                        stringResource(
                            ephyra.app.core.common.R.string.last_auto_backup_info,
                            relativeTimeSpanString(lastAutoBackup),
                        ),
                ),
            ),
        )
    }

    @Composable
    private fun getDataGroup(
        libraryPreferences: LibraryPreferences,
        chapterCache: ChapterCache,
    ): Preference.PreferenceGroup {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()

        var cacheReadableSizeSema by remember { mutableIntStateOf(0) }
        var cacheReadableSize by remember {
            mutableStateOf(context.stringResource(ephyra.app.core.common.R.string.calculating))
        }
        LaunchedEffect(cacheReadableSizeSema) {
            cacheReadableSize = chapterCache.getReadableSize()
        }

        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.pref_storage_usage),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.CustomPreference(
                    title = stringResource(ephyra.app.core.common.R.string.pref_storage_usage),
                ) {
                    BasePreferenceWidget(
                        subcomponent = {
                            StorageInfo(
                                modifier = Modifier.padding(horizontal = PrefsHorizontalPadding),
                            )
                        },
                    )
                },

                Preference.PreferenceItem.TextPreference(
                    title = stringResource(ephyra.app.core.common.R.string.pref_clear_chapter_cache),
                    subtitle = stringResource(ephyra.app.core.common.R.string.used_cache, cacheReadableSize),
                    onClick = {
                        scope.launchNonCancellable {
                            try {
                                val deletedFiles = chapterCache.clear()
                                withContext(Dispatchers.Main) {
                                    context.toast(
                                        context.stringResource(
                                            ephyra.app.core.common.R.string.cache_deleted,
                                            deletedFiles,
                                        ),
                                    )
                                    cacheReadableSizeSema++
                                }
                            } catch (e: Throwable) {
                                logcat(LogPriority.ERROR, e)
                                withContext(Dispatchers.Main) {
                                    context.toast(ephyra.app.core.common.R.string.cache_delete_error)
                                }
                            }
                        }
                    },
                ),
                Preference.PreferenceItem.SwitchPreference(
                    preference = libraryPreferences.autoClearChapterCache(),
                    title = stringResource(ephyra.app.core.common.R.string.pref_auto_clear_chapter_cache),
                ),
            ),
        )
    }

    @Composable
    private fun getExportGroup(
        getFavorites: GetFavorites,
        libraryExporter: LibraryExporter,
    ): Preference.PreferenceGroup {
        var showDialog by remember { mutableStateOf(false) }
        var exportOptions by remember {
            mutableStateOf(
                LibraryExporter.ExportOptions(
                    includeTitle = true,
                    includeAuthor = true,
                    includeArtist = true,
                ),
            )
        }

        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        var favorites by remember { mutableStateOf<List<Manga>>(emptyList()) }
        LaunchedEffect(Unit) {
            favorites = getFavorites.await()
        }

        val saveFileLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument("text/csv"),
        ) { uri ->
            uri?.let {
                scope.launch {
                    libraryExporter.exportToCsv(
                        uriString = it.toString(),
                        favorites = favorites,
                        options = exportOptions,
                        onExportComplete = {
                            scope.launch(Dispatchers.Main) {
                                context.toast(ephyra.app.core.common.R.string.library_exported)
                            }
                        },
                    )
                }
            }
        }

        if (showDialog) {
            ColumnSelectionDialog(
                options = exportOptions,
                onConfirm = { options ->
                    exportOptions = options
                    saveFileLauncher.launch("ephyra_library.csv")
                },
                onDismissRequest = { showDialog = false },
            )
        }

        return Preference.PreferenceGroup(
            title = stringResource(ephyra.app.core.common.R.string.export),
            preferenceItems = persistentListOf(
                Preference.PreferenceItem.TextPreference(
                    title = stringResource(ephyra.app.core.common.R.string.library_list),
                    onClick = { showDialog = true },
                ),
            ),
        )
    }

    @Composable
    private fun ColumnSelectionDialog(
        options: LibraryExporter.ExportOptions,
        onConfirm: (LibraryExporter.ExportOptions) -> Unit,
        onDismissRequest: () -> Unit,
    ) {
        var titleSelected by remember { mutableStateOf(options.includeTitle) }
        var authorSelected by remember { mutableStateOf(options.includeAuthor) }
        var artistSelected by remember { mutableStateOf(options.includeArtist) }

        AlertDialog(
            onDismissRequest = onDismissRequest,
            title = {
                Text(text = stringResource(ephyra.app.core.common.R.string.migration_dialog_what_to_include))
            },
            text = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = titleSelected,
                            onCheckedChange = { checked ->
                                titleSelected = checked
                                if (!checked) {
                                    authorSelected = false
                                    artistSelected = false
                                }
                            },
                        )
                        Text(text = stringResource(ephyra.app.core.common.R.string.title))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = authorSelected,
                            onCheckedChange = { authorSelected = it },
                            enabled = titleSelected,
                        )
                        Text(text = stringResource(ephyra.app.core.common.R.string.author))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = artistSelected,
                            onCheckedChange = { artistSelected = it },
                            enabled = titleSelected,
                        )
                        Text(text = stringResource(ephyra.app.core.common.R.string.artist))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onConfirm(
                            LibraryExporter.ExportOptions(
                                includeTitle = titleSelected,
                                includeAuthor = authorSelected,
                                includeArtist = artistSelected,
                            ),
                        )
                        onDismissRequest()
                    },
                ) {
                    Text(text = stringResource(ephyra.app.core.common.R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRequest) {
                    Text(text = stringResource(ephyra.app.core.common.R.string.action_cancel))
                }
            },
        )
    }
}
