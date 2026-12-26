package eu.kanade.tachiyomi.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.IOException
import java.io.InputStream

/**
 * Decodes images for extensions using the host app's decoder.
 *
 * @since tachiyomix 1.7
 */
@Suppress("Unused")
object ImageDecoder {

    /**
     * Optional host-supplied decoder (e.g., for AVIF/JPEG XL/HEIF). Falls back to
     * [BitmapFactory.decodeStream] with [Bitmap.Config.ARGB_8888].
     */
    @Volatile
    var delegate: ((InputStream) -> Bitmap)? = null

    /**
     * Decode an image, or the first frame of an animated one. Blocking; safe to call from
     * several threads.
     *
     * @since tachiyomix 1.7
     * @throws IOException if the image can't be decoded.
     */
    fun decode(stream: InputStream): Bitmap {
        delegate?.let { return it(stream) }
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeStream(stream, null, options)
            ?: throw IOException("Failed to decode image")
    }
}
