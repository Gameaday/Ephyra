package ephyra.app.extension

import android.content.Context
import android.graphics.drawable.Drawable
import ephyra.app.extension.api.ExtensionApi
import ephyra.app.extension.api.ExtensionUpdateNotifier
import ephyra.app.extension.model.LoadResult
import ephyra.app.extension.util.ExtensionInstallReceiver
import ephyra.app.extension.util.ExtensionInstaller
import ephyra.app.extension.util.ExtensionLoader
import ephyra.core.common.core.security.SecurityPreferences
import ephyra.core.common.util.system.logcat
import ephyra.domain.extension.interactor.TrustExtension
import ephyra.domain.extension.model.Extension
import ephyra.domain.extension.model.InstallStep
import ephyra.domain.source.model.StubSourceInfo
import ephyra.domain.source.service.SourcePreferences
import ephyra.presentation.core.util.system.toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import java.util.Locale
import ephyra.domain.extension.service.ExtensionManager as IExtensionManager

/**
 * The manager of extensions installed as another apk which extend the available sources. It handles
 * the retrieval of remotely available extensions as well as installing, updating and removing them.
 * To avoid malicious distribution, every extension must be signed and it will only be loaded if its
 * signature is trusted, otherwise the user will be prompted with a warning to trust it before being
 * loaded.
 */
class ExtensionManager(
    private val context: Context,
    private val preferences: SourcePreferences,
    private val trustExtension: TrustExtension,
    private val securityPreferences: SecurityPreferences,
    private val extensionLoader: ExtensionLoader,
    private val api: ExtensionApi,
    private val installer: ExtensionInstaller,
) : IExtensionManager {

    val scope = CoroutineScope(SupervisorJob())

    private val _isInitialized = MutableStateFlow(false)
    override val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val iconMap = mutableMapOf<String, Drawable>()

    private val installedExtensionMapFlow = MutableStateFlow(emptyMap<String, Extension.Installed>())
    override val installedExtensionsFlow = installedExtensionMapFlow.mapExtensions(scope)

    /**
     * The authoritative installed-extension map.
     *
     * [installedExtensionsFlow] is a derived list updated asynchronously through a `stateIn`
     * collector, so its `value` can lag a write. This StateFlow's `value` is updated synchronously
     * on assignment, which lets a consumer that is deciding "have the extensions loaded yet?" read
     * the loaded set at the exact moment [isInitialized] becomes true instead of the stale empty
     * one. `AndroidSourceManager` relies on that to avoid publishing a source map that contains
     * only the local source.
     */
    val installedExtensionsState: StateFlow<Map<String, Extension.Installed>> =
        installedExtensionMapFlow.asStateFlow()

    /**
     * A flat map from source ID → extension package name, derived from [installedExtensionMapFlow].
     * Rebuilt whenever the installed extension list changes; avoids O(n×m) scan in
     * [getExtensionPackage] / [getExtensionPackageAsFlow].
     */
    private val sourceIdToPkgFlow: StateFlow<Map<Long, String>> = installedExtensionMapFlow
        .map { extMap ->
            buildMap {
                extMap.values.forEach { ext ->
                    ext.sources.forEach { src -> put(src.descriptor.legacyId ?: 0L, ext.pkgName) }
                }
            }
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private val availableExtensionMapFlow = MutableStateFlow(emptyMap<String, Extension.Available>())
    override val availableExtensionsFlow = availableExtensionMapFlow.mapExtensions(scope)

    private val untrustedExtensionMapFlow = MutableStateFlow(emptyMap<String, Extension.Untrusted>())
    override val untrustedExtensionsFlow = untrustedExtensionMapFlow.mapExtensions(scope)

    private val failedExtensionMapFlow = MutableStateFlow(emptyMap<String, Extension.Failed>())
    override val failedExtensionsFlow = failedExtensionMapFlow.mapExtensions(scope)

    init {
        initExtensions()
        ExtensionInstallReceiver(InstallationListener(), extensionLoader).register(context)
    }

    private var subLanguagesEnabledOnFirstRun = preferences.enabledLanguages().isSet()

    override fun getExtensionPackage(sourceId: Long): String? {
        return sourceIdToPkgFlow.value[sourceId]
    }

    override fun getExtensionPackageAsFlow(sourceId: Long): Flow<String?> {
        return sourceIdToPkgFlow.map { it[sourceId] }
    }

    override fun getAppIconForSource(sourceId: Long): Drawable? {
        val pkgName = getExtensionPackage(sourceId) ?: return null

        iconMap[pkgName]?.let { return it }

        val appInfo = extensionLoader.getExtensionPackageInfoFromPkgName(context, pkgName)
            ?.applicationInfo ?: return null
        return appInfo.loadIcon(context.packageManager).also { iconMap[pkgName] = it }
    }

    override fun getExtensionIcon(pkgName: String, density: Int): Drawable? {
        val appInfo = extensionLoader.getExtensionPackageInfoFromPkgName(context, pkgName)
            ?.applicationInfo ?: return null
        val appResources = context.packageManager.getResourcesForApplication(appInfo)
        return try {
            appResources.getDrawableForDensity(appInfo.icon, density, null)
        } catch (e: Exception) {
            null
        }
    }

    private var availableExtensionsSourcesData: Map<Long, StubSourceInfo> = emptyMap()

    private fun setupAvailableExtensionsSourcesDataMap(extensions: List<Extension.Available>) {
        if (extensions.isEmpty()) return
        availableExtensionsSourcesData = extensions
            .flatMap { ext -> ext.sources.map { it.toStubSourceInfo() } }
            .associateBy { it.id }
    }

    fun getSourceData(id: Long) = availableExtensionsSourcesData[id]

    /**
     * Loads and registers the installed extensions.
     */
    private fun initExtensions() {
        scope.launch {
            try {
                val extensions = extensionLoader.loadExtensions(context)

                // A reload scans what is on disk, and the loader cannot know about pending
                // remote updates, so every freshly loaded extension reports `hasUpdate = false`.
                // Publishing that map verbatim wiped the update badges of every extension the user
                // had not updated yet: with several updates pending, updating one made the screen
                // look clean and forced backing out and re-entering to be offered the next update.
                // Reconcile against the previous state: keep a stale `hasUpdate` flag only while
                // the freshly loaded version still has a newer available version, so a
                // just-updated extension loses its badge and the still-pending ones keep theirs.
                val previousInstalled = installedExtensionMapFlow.value
                installedExtensionMapFlow.value = extensions
                    .filterIsInstance<LoadResult.Success>()
                    .associate { it.extension.pkgName to it.extension }
                    .mapValues { (pkgName, fresh) ->
                        val stale = previousInstalled[pkgName]
                        if (stale != null && stale.hasUpdate && fresh.updateExists()) {
                            fresh.copy(hasUpdate = true)
                        } else {
                            fresh
                        }
                    }

                untrustedExtensionMapFlow.value = extensions
                    .filterIsInstance<LoadResult.Untrusted>()
                    .associate { it.extension.pkgName to it.extension }

                // Every recognized-but-broken extension must be visible — never dropped
                // silently. Display name is derived from the package name since the APK
                // metadata could not be trusted/parsed.
                failedExtensionMapFlow.value = extensions
                    .filterIsInstance<LoadResult.Error>()
                    .mapNotNull { result ->
                        val pkgName = result.pkgName ?: return@mapNotNull null
                        Extension.Failed(
                            name = pkgName.substringAfterLast('.'),
                            pkgName = pkgName,
                            versionName = "",
                            versionCode = 0,
                            libVersion = 0.0,
                            reason = result.reason,
                            detail = result.detail,
                        )
                    }
                    .associateBy { it.pkgName }
            } catch (e: Throwable) {
                logcat(LogPriority.ERROR, e) { "Failed to load installed extensions" }
            } finally {
                // Always publish readiness. `AndroidSourceManager` waits on this before it marks
                // the source map complete, so a failed scan must not leave every source unresolved
                // and presented as "source not installed".
                _isInitialized.value = true
            }
        }
    }

    /**
     * Finds the available extensions in the [api] and updates [availableExtensionMapFlow].
     */
    override suspend fun findAvailableExtensions() {
        val extensions: List<Extension.Available> = try {
            api.findExtensions()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            withContext(Dispatchers.Main) { context.toast(ephyra.app.core.common.R.string.extension_api_error) }
            return
        }

        enableAdditionalSubLanguages(extensions)

        availableExtensionMapFlow.value = extensions.associateBy { it.pkgName }
        updatedInstalledExtensionsStatuses(extensions)
        setupAvailableExtensionsSourcesDataMap(extensions)
    }

    /**
     * Enables the additional sub-languages in the app first run. This addresses
     * the issue where users still need to enable some specific languages even when
     * the device language is inside that major group. As an example, if a user
     * has a zh device language, the app will also enable zh-Hans and zh-Hant.
     *
     * If the user have already changed the enabledLanguages preference value once,
     * the new languages will not be added to respect the user enabled choices.
     */
    private fun enableAdditionalSubLanguages(extensions: List<Extension.Available>) {
        if (subLanguagesEnabledOnFirstRun || extensions.isEmpty()) {
            return
        }

        val deviceLanguage = Locale.getDefault().language
        if (deviceLanguage.isBlank()) {
            return
        }

        // Use the source lang as some aren't present on the extension level.
        val availableLanguages = extensions
            .flatMap(Extension.Available::sources)
            .distinctBy(Extension.Available.Source::lang)
            .map(Extension.Available.Source::lang)

        val defaultLanguages = preferences.enabledLanguages().defaultValue()
        val languagesToEnable = availableLanguages.filter {
            it != deviceLanguage && (
                it.startsWith("$deviceLanguage-", ignoreCase = true) ||
                    it.startsWith("${deviceLanguage}_", ignoreCase = true)
                )
        }

        if (languagesToEnable.isNotEmpty()) {
            preferences.enabledLanguages().set(defaultLanguages + languagesToEnable)
        }
        subLanguagesEnabledOnFirstRun = true
    }

    /**
     * Sets the update field of the installed extensions with the given [availableExtensions].
     *
     * @param availableExtensions The list of extensions given by the [api].
     */
    private fun updatedInstalledExtensionsStatuses(availableExtensions: List<Extension.Available>) {
        if (availableExtensions.isEmpty()) {
            preferences.extensionUpdatesCount().set(0)
            return
        }

        val availableExtensionsMap = availableExtensions.associateBy { it.pkgName }
        val installedExtensionsMap = installedExtensionMapFlow.value.toMutableMap()
        var changed = false
        for ((pkgName, extension) in installedExtensionsMap) {
            val availableExt = availableExtensionsMap[pkgName]

            if (availableExt == null && !extension.isObsolete) {
                installedExtensionsMap[pkgName] = extension.copy(isObsolete = true)
                changed = true
            } else if (availableExt != null) {
                val hasUpdate = extension.updateExists(availableExt)
                if (extension.hasUpdate != hasUpdate || extension.repoUrl != availableExt.repoUrl) {
                    installedExtensionsMap[pkgName] = extension.copy(
                        hasUpdate = hasUpdate,
                        repoUrl = availableExt.repoUrl,
                    )
                    changed = true
                }
            }
        }
        if (changed) {
            installedExtensionMapFlow.value = installedExtensionsMap
        }
        updatePendingUpdatesCount()
    }

    /**
     * Returns a flow of the installation process for the given extension. It will complete
     * once the extension is installed or throws an error. The process will be canceled if
     * unsubscribed before its completion.
     *
     * @param extension The extension to be installed.
     */
    override fun installExtension(extension: Extension.Available): Flow<InstallStep> {
        return installer.downloadAndInstall(api.getApkUrl(extension), extension)
    }

    /**
     * Returns a flow of the installation process for the given extension. It will complete
     * once the extension is updated or throws an error. The process will be canceled if
     * unsubscribed before its completion.
     *
     * @param extension The extension to be updated.
     */
    override fun updateExtension(extension: Extension.Installed): Flow<InstallStep> {
        val availableExt = availableExtensionMapFlow.value[extension.pkgName] ?: return emptyFlow()
        return installExtension(availableExt)
    }

    override fun cancelInstallUpdateExtension(extension: Extension) {
        installer.cancelInstall(extension.pkgName)
    }

    /**
     * Sets to "installing" status of an extension installation.
     *
     * @param pkgName The package name of the extension.
     */
    fun setInstalling(pkgName: String) {
        installer.updateInstallStep(pkgName, InstallStep.Installing)
    }

    fun updateInstallStep(pkgName: String, step: InstallStep) {
        installer.updateInstallStep(pkgName, step)
    }

    /**
     * Uninstalls the extension that matches the given package name.
     *
     * @param extension The extension to uninstall.
     */
    override fun uninstallExtension(extension: Extension) {
        installer.uninstallApk(extension.pkgName)
    }

    /**
     * Uninstalls an extension APK by package name — used for entries known only
     * by package (e.g. extensions that failed to load and have no model object).
     */
    override fun uninstallExtensionByPkgName(pkgName: String) {
        installer.uninstallApk(pkgName)
        failedExtensionMapFlow.value -= pkgName
        untrustedExtensionMapFlow.value -= pkgName
    }

    override fun reloadExtensions() {
        initExtensions()
    }

    /**
     * Adds the given extension to the list of trusted extensions. It also loads in background the
     * now trusted extensions.
     *
     * @param extension the extension to trust
     */
    override suspend fun trust(extension: Extension.Untrusted) {
        trustExtension.trust(extension.pkgName, extension.versionCode, extension.signatureHash)

        untrustedExtensionMapFlow.value -= extension.pkgName

        when (val result = extensionLoader.loadExtensionFromPkgName(context, extension.pkgName)) {
            is LoadResult.Success -> {
                registerNewExtension(result.extension)
                failedExtensionMapFlow.value -= extension.pkgName
            }
            is LoadResult.Untrusted -> {
                untrustedExtensionMapFlow.value += result.extension
            }
            is LoadResult.Error -> {
                val pkgName = result.pkgName ?: extension.pkgName
                failedExtensionMapFlow.value += Extension.Failed(
                    name = extension.name,
                    pkgName = pkgName,
                    versionName = extension.versionName,
                    versionCode = extension.versionCode,
                    libVersion = extension.libVersion,
                    reason = result.reason,
                    detail = result.detail,
                )
            }
        }
    }

    /**
     * Registers the given extension in this and the source managers.
     *
     * @param extension The extension to be registered.
     */
    private fun registerNewExtension(extension: Extension.Installed) {
        installedExtensionMapFlow.value += extension
    }

    /**
     * Registers the given updated extension in this and the source managers previously removing
     * the outdated ones.
     *
     * @param extension The extension to be registered.
     */
    private fun registerUpdatedExtension(extension: Extension.Installed) {
        installedExtensionMapFlow.value += extension
    }

    /**
     * Unregisters the extension in this and the source managers given its package name. Note this
     * method is called for every uninstalled application in the system.
     *
     * @param pkgName The package name of the uninstalled application.
     */
    private fun unregisterExtension(pkgName: String) {
        installedExtensionMapFlow.value -= pkgName
        untrustedExtensionMapFlow.value -= pkgName
        failedExtensionMapFlow.value -= pkgName
        iconMap.remove(pkgName)
    }

    /**
     * Listener which receives events of the extensions being installed, updated or removed.
     */
    private inner class InstallationListener : ExtensionInstallReceiver.Listener {

        override fun onExtensionInstalled(extension: Extension.Installed) {
            registerNewExtension(extension.withUpdateCheck())
            updatePendingUpdatesCount()
        }

        override fun onExtensionUpdated(extension: Extension.Installed) {
            registerUpdatedExtension(extension.withUpdateCheck())
            updatePendingUpdatesCount()
        }

        override fun onExtensionUntrusted(extension: Extension.Untrusted) {
            installedExtensionMapFlow.value -= extension.pkgName
            untrustedExtensionMapFlow.value += extension
            updatePendingUpdatesCount()
        }

        override fun onPackageUninstalled(pkgName: String) {
            extensionLoader.uninstallPrivateExtension(context, pkgName)
            unregisterExtension(pkgName)
            updatePendingUpdatesCount()
        }
    }

    /**
     * Extension method to set the update field of an installed extension.
     */
    private fun Extension.Installed.withUpdateCheck(): Extension.Installed {
        return if (updateExists()) {
            copy(hasUpdate = true)
        } else {
            this
        }
    }

    private fun Extension.Installed.updateExists(availableExtension: Extension.Available? = null): Boolean {
        val availableExt = availableExtension
            ?: availableExtensionMapFlow.value[pkgName]
            ?: return false

        return (availableExt.versionCode > versionCode || availableExt.libVersion > libVersion)
    }

    private fun updatePendingUpdatesCount() {
        val pendingUpdateCount = installedExtensionMapFlow.value.values.count { it.hasUpdate }
        preferences.extensionUpdatesCount().set(pendingUpdateCount)
        if (pendingUpdateCount == 0) {
            ExtensionUpdateNotifier(context, securityPreferences).dismiss()
        }
    }

    private operator fun <T : Extension> Map<String, T>.plus(extension: T) = plus(extension.pkgName to extension)

    private fun <T : Extension> StateFlow<Map<String, T>>.mapExtensions(scope: CoroutineScope): StateFlow<List<T>> {
        return map { it.values.toList() }.stateIn(scope, SharingStarted.Lazily, value.values.toList())
    }
}
