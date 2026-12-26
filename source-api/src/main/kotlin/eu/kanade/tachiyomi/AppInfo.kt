package eu.kanade.tachiyomi

import ephyra.core.common.util.system.ImageUtil
import eu.kanade.tachiyomi.source.model.SManga

/**
 * Host application info exposed to extensions.
 * Follows the canonical Tachiyomi/Mihon extension-lib ABI contract.
 */
@Suppress("UNUSED")
object AppInfo {
    @Volatile
    private var versionCode: Int = 1

    @Volatile
    private var versionName: String = "1.0.0"

    @Volatile
    private var maxContentRating: SManga.ContentRating = SManga.ContentRating.Adults

    /**
     * Initializes the host application info.
     * Called by the host application on startup.
     */
    fun init(versionCode: Int, versionName: String) {
        this.versionCode = versionCode
        this.versionName = versionName
    }

    /**
     * Version code of the host application. May be useful for sharing as User-Agent information.
     * Note that this value differs between forks so logic should not rely on it.
     *
     * @since extension-lib 1.3
     */
    fun getVersionCode(): Int = versionCode

    /**
     * Version name of the host application. May be useful for sharing as User-Agent information.
     * Note that this value differs between forks so logic should not rely on it.
     *
     * @since extension-lib 1.3
     */
    fun getVersionName(): String = versionName

    /**
     * A list of supported image MIME types by the reader.
     * e.g. ["image/jpeg", "image/png", ...]
     *
     * @since extension-lib 1.5
     */
    fun getSupportedImageMimeTypes(): List<String> = ImageUtil.ImageType.entries.map { it.mime }

    /**
     * Highest [SManga.ContentRating] the user allows in the app.
     *
     * Defaults to [SManga.ContentRating.Adults] until the host app sets a stricter preference.
     *
     * @since tachiyomix 1.7
     */
    fun getMaxContentRating(): SManga.ContentRating = maxContentRating

    fun setMaxContentRating(rating: SManga.ContentRating) {
        maxContentRating = rating
    }
}
