package ephyra.presentation.core.theme

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Holds the glassmorphic surface-alpha contract: a branded theme with
 * translucent surfaces must apply that alpha to *every* surface role that can
 * back UI, or the frosted-glass effect breaks on whichever role was missed.
 *
 * The defect this pins: `applyBrandedAlpha` covered `surface`,
 * `surfaceVariant` and `surfaceContainer*` but not `surfaceBright` /
 * `surfaceDim`, so menus, dialogs and elevated cards rendered as opaque panels
 * inside an otherwise translucent Ephyra theme.
 */
class BrandedAlphaTest {

    @Test
    fun `glass config makes surfaceBright and surfaceDim translucent`() {
        val base = lightColorScheme(
            surface = Color.White,
            surfaceBright = Color.White,
            surfaceDim = Color.White,
            surfaceContainer = Color.White,
            surfaceContainerHigh = Color.White,
        )

        val applied = base.applyBrandedAlpha(EphyraThemeConfig)

        // Compose packs sRGB colors into 8 bits per channel, so an alpha of 0.94
        // round-trips as round(0.94 * 255) / 255 ≈ 0.9412. The tolerance covers
        // that quantization; the property under test is "translucent, at the
        // container alpha", not bit-exactness.
        assertEquals(EphyraThemeConfig.containerAlpha, applied.surfaceBright.alpha, TOLERANCE)
        assertEquals(EphyraThemeConfig.containerAlpha, applied.surfaceDim.alpha, TOLERANCE)
        assertTrue(applied.surfaceBright.alpha < 1f, "surfaceBright must be translucent")
        assertTrue(applied.surfaceDim.alpha < 1f, "surfaceDim must be translucent")
    }

    @Test
    fun `opaque config leaves every surface untouched`() {
        val base = lightColorScheme(
            surface = Color.White,
            surfaceBright = Color.White,
            surfaceDim = Color.White,
        )

        // Default BrandedThemeConfig has surfaceAlpha = containerAlpha = 1.0.
        val applied = base.applyBrandedAlpha(BrandedThemeConfig())

        assertEquals(1f, applied.surface.alpha, TOLERANCE)
        assertEquals(1f, applied.surfaceBright.alpha, TOLERANCE)
        assertEquals(1f, applied.surfaceDim.alpha, TOLERANCE)
    }

    private companion object {
        // 8-bit alpha quantization is ±1/255 ≈ 0.004; 0.01 is a safe bound.
        const val TOLERANCE = 0.01f
    }
}
