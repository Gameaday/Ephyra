package ephyra.app.extension.util

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.core.content.pm.PackageInfoCompat
import ephyra.app.extension.model.LoadResult
import ephyra.app.util.system.DelegateLastClassLoaderCompat
import ephyra.core.common.util.lang.Hash
import ephyra.core.common.util.storage.copyAndSetReadOnlyTo
import ephyra.core.common.util.system.logcat
import ephyra.domain.extension.interactor.TrustExtension
import ephyra.domain.extension.model.Extension
import ephyra.domain.extension.model.ExtensionPackageInfo
import ephyra.domain.extension.model.LoadFailureReason
import ephyra.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import logcat.LogPriority
import java.io.File
import kotlin.math.abs
import kotlin.math.round

/**
 * Class that handles the loading of the extensions. Supports two kinds of extensions:
 *
 * 1. Shared extension: This extension is installed to the system with package
 * installer, so other variants of Tachiyomi and its forks can also use this extension.
 *
 * 2. Private extension: This extension is put inside private data directory of the
 * running app, so this extension can only be used by the running app and not shared
 * with other apps.
 *
 * When both kinds of extensions are installed with a same package name, shared
 * extension will be used unless the version codes are different. In that case the
 * one with higher version code will be used.
 */
class ExtensionLoader(
    private val preferences: SourcePreferences,
    private val trustExtension: TrustExtension,
) {

    companion object {
        private const val EXTENSION_FEATURE = "tachiyomi.extension"
        private const val METADATA_SOURCE_CLASS = "tachiyomi.extension.class"
        private const val METADATA_SOURCE_FACTORY = "tachiyomi.extension.factory"
        private const val METADATA_NSFW = "tachiyomi.extension.nsfw"

        // New-format metadata keys introduced by Mihon's updated extension structure.
        // Read first, falling back to the legacy keys above for older APKs.
        private const val METADATA_MIX_NAME = "tachiyomix.name"
        private const val METADATA_MIX_EXTENSION_LIB = "tachiyomix.extensionLib"
        private const val METADATA_MIX_CONTENT_WARNING = "tachiyomix.contentWarning"

        /**
         * Extension library versions supported by the loader.
         *
         * **1.6 only, deliberately.** 1.4 and 1.5 are refused rather than tolerated. Carrying them
         * meant carrying their whole deprecated surface — `fetchImageUrl`, `imageUrlRequest`,
         * `imageUrlParse`, the `Observable` catalogue methods — and that surface is where every
         * reported extension failure came from: an app-side probe enumerating methods that upstream
         * has since deleted, disagreeing with what the extension actually overrides. That surface is
         * now **gone from `source-api`** (WS1 of `doc/UPSTREAM_MIHON_0_21_1_ADOPTION_PLAN.md`), so the
         * refusal is no longer the only thing standing between the app and the dead chain.
         *
         * Upstream `tachiyomix` makes the same call. Its `[Unreleased]` changelog removes
         * `HttpSource.fetchImageUrl`, `HttpSource.xxxRequest`/`xxxParse` (except `imageRequest`) and
         * the RxJava dependency "with no replacement", so a 1.6 extension in circulation cannot be
         * using them. Keeping the older versions supported meant maintaining an API that no longer
         * has any users.
         *
         * Refusing is also the better failure. An extension declaring 1.4 is rejected with
         * `UNSUPPORTED_LIB_VERSION` at load time — a clear, reported refusal — rather than loaded and
         * then failing per page in ways that read as image-pipeline bugs.
         *
         * **The 1.6 contract this relies on:** `getPageList` populates `Page.imageUrl`, and
         * `getImageUrl` is the fallback for a source that does not. `Page.url` is *not* an image
         * address and is never treated as one.
         */
        val SUPPORTED_LIB_VERSIONS = listOf(1.6)
        const val LIB_VERSION_MIN = 1.6
        const val LIB_VERSION_MAX = 1.6

        fun isLibVersionSupported(libVersion: Double?): Boolean =
            libVersion != null && SUPPORTED_LIB_VERSIONS.any { abs(it - libVersion) < 0.001 }

        private const val PRIVATE_EXTENSION_EXTENSION = "ext"
    }

    private val packageFlags = PackageManager.GET_CONFIGURATIONS or
        PackageManager.GET_META_DATA or
        PackageManager.GET_SIGNING_CERTIFICATES

    private fun getPrivateExtensionDir(context: Context) = File(context.filesDir, "exts")

    fun installPrivateExtensionFile(context: Context, file: File): Boolean {
        val extension = context.packageManager.getPackageArchiveInfo(file.absolutePath, packageFlags)
            ?.takeIf { isPackageAnExtension(it) } ?: return false
        val currentExtension = getExtensionPackageInfoFromPkgName(context, extension.packageName)

        if (currentExtension != null) {
            if (PackageInfoCompat.getLongVersionCode(extension) <
                PackageInfoCompat.getLongVersionCode(currentExtension)
            ) {
                logcat(LogPriority.ERROR) { "Installed extension version is higher. Downgrading is not allowed." }
                return false
            }

            val extensionSignatures = getSignatures(extension)
            if (extensionSignatures.isNullOrEmpty()) {
                logcat(LogPriority.ERROR) { "Extension to be installed is not signed." }
                return false
            }

            if (!extensionSignatures.containsAll(getSignatures(currentExtension) ?: return false)) {
                logcat(LogPriority.ERROR) { "Installed extension signature is not matched." }
                return false
            }
        }

        val target = File(getPrivateExtensionDir(context), "${extension.packageName}.$PRIVATE_EXTENSION_EXTENSION")
        return try {
            target.delete()
            file.copyAndSetReadOnlyTo(target, overwrite = true)
            if (currentExtension != null) {
                ExtensionInstallReceiver.notifyReplaced(context, extension.packageName)
            } else {
                ExtensionInstallReceiver.notifyAdded(context, extension.packageName)
            }
            true
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to copy extension file." }
            target.delete()
            false
        }
    }

    fun uninstallPrivateExtension(context: Context, pkgName: String) {
        File(getPrivateExtensionDir(context), "$pkgName.$PRIVATE_EXTENSION_EXTENSION").delete()
    }

    /**
     * Return a list of all the available extensions initialized concurrently.
     *
     * @param context The application context.
     */
    suspend fun loadExtensions(context: Context): List<LoadResult> {
        val pkgManager = context.packageManager
        val loadNsfwSource = preferences.showNsfwSource().get()

        val installedPkgs =
            pkgManager.getInstalledPackages(PackageManager.PackageInfoFlags.of(packageFlags.toLong()))

        val sharedExtPkgs = installedPkgs
            .asSequence()
            .filter { isPackageAnExtension(it) }
            .map { ExtensionInfo(packageInfo = it, isShared = true) }

        val privateExtPkgs = getPrivateExtensionDir(context)
            .listFiles()
            ?.asSequence()
            ?.filter { it.isFile && it.extension == PRIVATE_EXTENSION_EXTENSION }
            ?.mapNotNull {
                // Just in case, since Android 14+ requires them to be read-only
                if (it.canWrite()) {
                    it.setReadOnly()
                }

                val path = it.absolutePath
                pkgManager.getPackageArchiveInfo(path, packageFlags)
                    ?.takeIf { pkg -> pkg.applicationInfo != null }
                    ?.apply { applicationInfo!!.fixBasePaths(path) }
            }
            ?.filter { isPackageAnExtension(it) }
            ?.map { ExtensionInfo(packageInfo = it, isShared = false) }
            ?: emptySequence()

        val extPkgs = (sharedExtPkgs + privateExtPkgs)
            // Remove duplicates. Shared takes priority than private by default
            .distinctBy { it.packageInfo.packageName }
            // Compare version number
            .mapNotNull { sharedPkg ->
                val privatePkg = privateExtPkgs
                    .singleOrNull { it.packageInfo.packageName == sharedPkg.packageInfo.packageName }
                selectExtensionPackage(sharedPkg, privatePkg)
            }
            .toList()

        if (extPkgs.isEmpty()) return emptyList()

        // Load each extension concurrently and wait for completion.
        // supervisorScope ensures a failure in one extension doesn't cancel the others.
        return supervisorScope {
            extPkgs.map { extInfo ->
                async {
                    try {
                        loadExtension(context, extInfo, loadNsfwSource)
                    } catch (e: Throwable) {
                        logcat(LogPriority.ERROR, e) {
                            "Unexpected error loading extension ${extInfo.packageInfo.packageName}"
                        }
                        LoadResult.Error(
                            pkgName = extInfo.packageInfo.packageName,
                            reason = LoadFailureReason.UNEXPECTED_ERROR,
                            detail = e.message,
                        )
                    }
                }
            }.awaitAll()
        }
    }

    /**
     * Attempts to load an extension from the given package name. It checks if the extension
     * contains the required feature flag before trying to load it.
     */
    suspend fun loadExtensionFromPkgName(context: Context, pkgName: String): LoadResult {
        val extensionPackage = getExtensionInfoFromPkgName(context, pkgName)
        if (extensionPackage == null) {
            logcat(LogPriority.ERROR) { "Extension package is not found ($pkgName)" }
            return LoadResult.Error(pkgName, LoadFailureReason.PACKAGE_NOT_FOUND)
        }
        val loadNsfwSource = preferences.showNsfwSource().get()
        return loadExtension(context, extensionPackage, loadNsfwSource)
    }

    fun getExtensionPackageInfoFromPkgName(context: Context, pkgName: String): PackageInfo? {
        return getExtensionInfoFromPkgName(context, pkgName)?.packageInfo
    }

    private fun getExtensionInfoFromPkgName(context: Context, pkgName: String): ExtensionInfo? {
        val privateExtensionFile = File(getPrivateExtensionDir(context), "$pkgName.$PRIVATE_EXTENSION_EXTENSION")
        val privatePkg = if (privateExtensionFile.isFile) {
            context.packageManager.getPackageArchiveInfo(privateExtensionFile.absolutePath, packageFlags)
                ?.takeIf { isPackageAnExtension(it) }
                ?.takeIf { it.applicationInfo != null }
                ?.let {
                    it.applicationInfo!!.fixBasePaths(privateExtensionFile.absolutePath)
                    ExtensionInfo(
                        packageInfo = it,
                        isShared = false,
                    )
                }
        } else {
            null
        }

        val sharedPkg = try {
            val packageInfo = context.packageManager.getPackageInfo(
                pkgName,
                PackageManager.PackageInfoFlags.of(packageFlags.toLong()),
            )
            packageInfo.takeIf { isPackageAnExtension(it) }
                ?.let {
                    ExtensionInfo(
                        packageInfo = it,
                        isShared = true,
                    )
                }
        } catch (error: PackageManager.NameNotFoundException) {
            null
        }

        return selectExtensionPackage(sharedPkg, privatePkg)
    }

    /**
     * Loads an extension
     *
     * @param context The application context.
     * @param extensionInfo The extension to load.
     */
    private suspend fun loadExtension(
        context: Context,
        extensionInfo: ExtensionInfo,
        loadNsfwSource: Boolean,
    ): LoadResult {
        val pkgManager = context.packageManager
        val pkgInfo = extensionInfo.packageInfo
        val appInfo = pkgInfo.applicationInfo ?: run {
            logcat(LogPriority.ERROR) { "Extension ${pkgInfo.packageName} has null applicationInfo" }
            return LoadResult.Error(pkgInfo.packageName, LoadFailureReason.NO_METADATA, "null applicationInfo")
        }
        val pkgName = pkgInfo.packageName

        val metaData = appInfo.metaData
        if (metaData == null) {
            logcat(LogPriority.ERROR) { "Extension $pkgName has no meta-data" }
            return LoadResult.Error(pkgName, LoadFailureReason.NO_METADATA)
        }

        // Prefer the new-format `tachiyomix.name` metadata; fall back to the
        // application label, stripping both legacy naming prefixes.
        val extName = metaData.getString(METADATA_MIX_NAME)?.takeUnless { it.isBlank() }
            ?: pkgManager.getApplicationLabel(appInfo).toString()
                .substringAfter("Tachiyomi: ")
                .substringAfter("Mihon: ")
        val versionName = pkgInfo.versionName
        val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)

        if (versionName.isNullOrEmpty()) {
            logcat(LogPriority.WARN) { "Missing versionName for extension $extName" }
            return LoadResult.Error(pkgName, LoadFailureReason.MISSING_VERSION_NAME)
        }

        // Validate lib version. New-format extensions declare it explicitly via
        // `tachiyomix.extensionLib`; older ones encode it in the version name
        // (e.g. "1.4.6" -> 1.4). If neither source yields a version, assume the
        // legacy minimum rather than rejecting the APK — a real Mihon APK that
        // simply lacks the metadata key should still load.
        val parsedLibVersion = metaData.getString(METADATA_MIX_EXTENSION_LIB)?.toDoubleOrNull()
            ?: metaData.getFloat(METADATA_MIX_EXTENSION_LIB, -1f).takeIf { it > 0f }?.toString()?.toDoubleOrNull()
            ?: versionName.substringBeforeLast('.').toDoubleOrNull()
        val rawLibVersion = parsedLibVersion ?: LIB_VERSION_MIN
        val libVersion = SUPPORTED_LIB_VERSIONS.firstOrNull { abs(it - rawLibVersion) < 0.001 }
            ?: (round(rawLibVersion * 100.0) / 100.0)
        if (!isLibVersionSupported(libVersion)) {
            logcat(LogPriority.WARN) {
                "Lib version is $libVersion, while only versions " +
                    "$SUPPORTED_LIB_VERSIONS are allowed"
            }
            return LoadResult.Error(
                pkgName,
                LoadFailureReason.UNSUPPORTED_LIB_VERSION,
                detail = "extension-lib $libVersion, supported: $SUPPORTED_LIB_VERSIONS",
            )
        }

        val signatures = getSignatures(pkgInfo)
        if (signatures.isNullOrEmpty()) {
            logcat(LogPriority.WARN) { "Package $pkgName isn't signed" }
            return LoadResult.Error(pkgName, LoadFailureReason.UNSIGNED)
        } else if (!trustExtension.isTrusted(
                ExtensionPackageInfo(pkgInfo.packageName, PackageInfoCompat.getLongVersionCode(pkgInfo)),
                signatures,
            )
        ) {
            val extension = Extension.Untrusted(
                extName,
                pkgName,
                versionName,
                versionCode,
                libVersion,
                signatures.last(),
            )
            logcat(LogPriority.WARN) { "Extension $pkgName isn't trusted" }
            return LoadResult.Untrusted(extension)
        }

        val isNsfw = metaData.getInt(METADATA_NSFW) == 1
        // New-format extensions declare a content warning string; surface it so the
        // UI can show the same advisory Mihon does. Falls back to the legacy NSFW bit.
        val contentWarning = metaData.getString(METADATA_MIX_CONTENT_WARNING)?.takeUnless { it.isBlank() }
        if (!loadNsfwSource && isNsfw) {
            logcat(LogPriority.WARN) { "NSFW extension $pkgName not allowed" }
            return LoadResult.Error(pkgName, LoadFailureReason.NSFW_NOT_ALLOWED)
        }

        val classLoader = try {
            // Delegate-last resolution matches Mihon's current extension loading
            // semantics: the extension's own classes take priority, but any class it
            // does not bundle resolves against the host (shared extension-lib classes
            // such as OkHttp/Jsoup provided by Ephyra). This is required for the new
            // Mihon extension structure (extension-lib 1.6) and remains compatible
            // with 1.4/1.5 extensions.
            DelegateLastClassLoaderCompat(appInfo.sourceDir, context.classLoader)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Extension load error: $extName ($pkgName)" }
            return LoadResult.Error(pkgName, LoadFailureReason.CLASSLOADER_ERROR, e.message)
        }

        val sourceClassName = metaData.getString(METADATA_SOURCE_CLASS)
        if (sourceClassName.isNullOrEmpty()) {
            logcat(LogPriority.ERROR) { "Extension $pkgName missing required source class metadata" }
            return LoadResult.Error(
                pkgName,
                LoadFailureReason.SOURCE_INSTANTIATION_FAILED,
                "missing source class metadata",
            )
        }

        val sources = sourceClassName
            .split(";")
            .map {
                val sourceClass = it.trim()
                if (sourceClass.startsWith(".")) {
                    pkgInfo.packageName + sourceClass
                } else {
                    sourceClass
                }
            }
            .flatMap {
                try {
                    when (val obj = Class.forName(it, false, classLoader).getDeclaredConstructor().newInstance()) {
                        is Source -> listOf(obj)
                        is SourceFactory -> obj.createSources()
                        else -> throw Exception("Unknown source class type: ${obj.javaClass}")
                    }
                } catch (e: Throwable) {
                    logcat(LogPriority.ERROR, e) { "Extension load error: $extName ($it)" }
                    return LoadResult.Error(pkgName, LoadFailureReason.SOURCE_INSTANTIATION_FAILED, it)
                }
            }

        val langs = sources.filterIsInstance<CatalogueSource>()
            .map { it.lang }
            .toSet()
        val lang = when (langs.size) {
            0 -> ""
            1 -> langs.first()
            else -> "all"
        }

        val extension = Extension.Installed(
            name = extName,
            pkgName = pkgName,
            versionName = versionName,
            versionCode = versionCode,
            libVersion = libVersion,
            lang = lang,
            isNsfw = isNsfw,
            sources = sources.map { ephyra.source.api.LegacySourceGateway(it) },
            pkgFactory = metaData.getString(METADATA_SOURCE_FACTORY),
            icon = appInfo.loadIcon(pkgManager),
            isShared = extensionInfo.isShared,
        )
        return LoadResult.Success(extension)
    }

    /**
     * Choose which extension package to use based on version code
     *
     * @param shared extension installed to system
     * @param private extension installed to data directory
     */
    private fun selectExtensionPackage(shared: ExtensionInfo?, private: ExtensionInfo?): ExtensionInfo? {
        when {
            private == null && shared != null -> return shared
            shared == null && private != null -> return private
            shared == null && private == null -> return null
        }

        return if (PackageInfoCompat.getLongVersionCode(shared!!.packageInfo) >=
            PackageInfoCompat.getLongVersionCode(private!!.packageInfo)
        ) {
            shared
        } else {
            private
        }
    }

    /**
     * Returns true if the given package is an extension.
     *
     * @param pkgInfo The package info of the application.
     */
    private fun isPackageAnExtension(pkgInfo: PackageInfo): Boolean {
        return pkgInfo.reqFeatures.orEmpty().any { it.name == EXTENSION_FEATURE } ||
            pkgInfo.applicationInfo?.metaData?.containsKey(METADATA_SOURCE_CLASS) == true ||
            pkgInfo.applicationInfo?.metaData?.containsKey(METADATA_MIX_NAME) == true ||
            pkgInfo.packageName.startsWith("eu.kanade.tachiyomi.extension.") ||
            pkgInfo.packageName.startsWith("mihon.app.extension.") ||
            pkgInfo.packageName.startsWith("app.ephyra.extension.")
    }

    /**
     * Returns the signatures of the package or null if it's not signed.
     *
     * @param pkgInfo The package info of the application.
     * @return List SHA256 digest of the signatures
     */
    private fun getSignatures(pkgInfo: PackageInfo): List<String>? {
        val signingInfo = pkgInfo.signingInfo ?: return null
        return if (signingInfo.hasMultipleSigners()) {
            signingInfo.apkContentsSigners
        } else {
            signingInfo.signingCertificateHistory
        }
            ?.map { Hash.sha256(it.toByteArray()) }
            ?.toList()
    }

    /**
     * On Android 13+ the ApplicationInfo generated by getPackageArchiveInfo doesn't
     * have sourceDir which breaks assets loading (used for getting icon here).
     */
    private fun ApplicationInfo.fixBasePaths(apkPath: String) {
        if (sourceDir == null) {
            sourceDir = apkPath
        }
        if (publicSourceDir == null) {
            publicSourceDir = apkPath
        }
    }

    private data class ExtensionInfo(
        val packageInfo: PackageInfo,
        val isShared: Boolean,
    )
}
