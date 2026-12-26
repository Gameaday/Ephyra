package ephyra.app.extension

import ephyra.app.extension.util.ExtensionLoader
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.math.round

class ExtensionLoaderVersionTest {

    @Test
    fun `isLibVersionSupported accepts exact double versions`() {
        assertTrue(ExtensionLoader.isLibVersionSupported(1.6))
        assertTrue(ExtensionLoader.isLibVersionSupported(1.7))
    }

    /**
     * The supported set is 1.6 and 1.7, and 1.4/1.5 remain refused deliberately because the
     * deprecated RxJava / image-URL fetch-and-parse ABI has been removed from `source-api`.
     */
    @Test
    fun `1_6 and 1_7 are supported and pre-1_6 versions are refused`() {
        assertEquals(listOf(1.6, 1.7), ExtensionLoader.SUPPORTED_LIB_VERSIONS)
        assertEquals(1.6, ExtensionLoader.LIB_VERSION_MIN)
        assertEquals(1.7, ExtensionLoader.LIB_VERSION_MAX)

        assertFalse(
            ExtensionLoader.isLibVersionSupported(1.4),
            "1.4 is refused deliberately — see doc/EXTENSION_COMPATIBILITY.md",
        )
        assertFalse(
            ExtensionLoader.isLibVersionSupported(1.5),
            "1.5 is refused deliberately — see doc/EXTENSION_COMPATIBILITY.md",
        )
    }

    @Test
    fun `isLibVersionSupported accepts float-to-double converted versions with IEEE-754 mantissa noise`() {
        // In Android manifests, numeric metadata values are read as 32-bit floats.
        val float16AsDouble = 1.6f.toDouble()
        val float17AsDouble = 1.7f.toDouble()
        val float14AsDouble = 1.4f.toDouble()
        val float15AsDouble = 1.5f.toDouble()

        assertTrue(ExtensionLoader.isLibVersionSupported(float16AsDouble))
        assertTrue(ExtensionLoader.isLibVersionSupported(float17AsDouble))
        assertFalse(ExtensionLoader.isLibVersionSupported(float14AsDouble))
        assertFalse(ExtensionLoader.isLibVersionSupported(float15AsDouble))
    }

    @Test
    fun `isLibVersionSupported rejects unsupported versions`() {
        assertFalse(ExtensionLoader.isLibVersionSupported(null))
        assertFalse(ExtensionLoader.isLibVersionSupported(1.0))
        assertFalse(ExtensionLoader.isLibVersionSupported(1.2))
        assertFalse(ExtensionLoader.isLibVersionSupported(1.3))
        assertFalse(ExtensionLoader.isLibVersionSupported(1.8))
        assertFalse(ExtensionLoader.isLibVersionSupported(2.0))
        assertFalse(ExtensionLoader.isLibVersionSupported(-1.0))
    }

    @Test
    fun `canonical version normalization maps IEEE-754 artifacts to exact supported double`() {
        val rawVersion16 = 1.6f.toDouble()
        val normalized16 = ExtensionLoader.SUPPORTED_LIB_VERSIONS.firstOrNull { abs(it - rawVersion16) < 0.001 }
            ?: (round(rawVersion16 * 100.0) / 100.0)
        assertEquals(1.6, normalized16)

        val rawVersion17 = 1.7f.toDouble()
        val normalized17 = ExtensionLoader.SUPPORTED_LIB_VERSIONS.firstOrNull { abs(it - rawVersion17) < 0.001 }
            ?: (round(rawVersion17 * 100.0) / 100.0)
        assertEquals(1.7, normalized17)

        val rawVersion14 = 1.4f.toDouble()
        val normalized14 = ExtensionLoader.SUPPORTED_LIB_VERSIONS.firstOrNull { abs(it - rawVersion14) < 0.001 }
            ?: (round(rawVersion14 * 100.0) / 100.0)
        assertEquals(1.4, normalized14)
        assertFalse(ExtensionLoader.isLibVersionSupported(normalized14))
    }
}
