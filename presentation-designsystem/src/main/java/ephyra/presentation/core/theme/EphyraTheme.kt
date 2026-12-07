package ephyra.presentation.core.theme

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import ephyra.domain.ui.UiPreferences
import ephyra.domain.ui.model.AppTheme
import ephyra.presentation.core.theme.colorscheme.AtollaColorScheme
import ephyra.presentation.core.theme.colorscheme.BaseColorScheme
import ephyra.presentation.core.theme.colorscheme.CatppuccinColorScheme
import ephyra.presentation.core.theme.colorscheme.DefaultColorScheme
import ephyra.presentation.core.theme.colorscheme.EphyraColorScheme
import ephyra.presentation.core.theme.colorscheme.GreenAppleColorScheme
import ephyra.presentation.core.theme.colorscheme.LavenderColorScheme
import ephyra.presentation.core.theme.colorscheme.MidnightDuskColorScheme
import ephyra.presentation.core.theme.colorscheme.MonetColorScheme
import ephyra.presentation.core.theme.colorscheme.MonochromeColorScheme
import ephyra.presentation.core.theme.colorscheme.NagareColorScheme
import ephyra.presentation.core.theme.colorscheme.NordColorScheme
import ephyra.presentation.core.theme.colorscheme.StrawberryColorScheme
import ephyra.presentation.core.theme.colorscheme.TakoColorScheme
import ephyra.presentation.core.theme.colorscheme.TealTurqoiseColorScheme
import ephyra.presentation.core.theme.colorscheme.TidalWaveColorScheme
import ephyra.presentation.core.theme.colorscheme.YinYangColorScheme
import ephyra.presentation.core.theme.colorscheme.YotsubaColorScheme
import ephyra.presentation.designsystem.util.LocalUiPreferences
import ephyra.presentation.designsystem.util.collectAsState

@Composable
fun EphyraTheme(
    appTheme: AppTheme? = null,
    amoled: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val uiPreferences = LocalUiPreferences.current
    val currentAppTheme by uiPreferences.appTheme().collectAsState()
    val currentAmoled by uiPreferences.themeDarkAmoled().collectAsState()
    BaseEphyraTheme(
        appTheme = appTheme ?: currentAppTheme,
        isAmoled = amoled ?: currentAmoled,
        content = content,
    )
}

@Composable
fun EphyraPreviewTheme(
    appTheme: AppTheme = AppTheme.DEFAULT,
    isAmoled: Boolean = false,
    content: @Composable () -> Unit,
) = BaseEphyraTheme(appTheme, isAmoled, content)

@Composable
private fun BaseEphyraTheme(
    appTheme: AppTheme,
    isAmoled: Boolean,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val brandedConfig = remember(appTheme) { getBrandedThemeConfig(appTheme) }
    val shapes = remember(brandedConfig) { brandedConfig.toShapes() }

    CompositionLocalProvider(LocalBrandedTheme provides brandedConfig) {
        MaterialTheme(
            colorScheme = remember(appTheme, isDark, isAmoled, context) {
                getThemeColorScheme(
                    context = context,
                    appTheme = appTheme,
                    isDark = isDark,
                    isAmoled = isAmoled,
                ).applyBrandedAlpha(brandedConfig)
            },
            typography = remember(brandedConfig) { buildBrandedTypography(brandedConfig) },
            shapes = shapes,
            content = content,
        )
    }
}

private fun getThemeColorScheme(
    context: Context,
    appTheme: AppTheme,
    isDark: Boolean,
    isAmoled: Boolean,
): ColorScheme {
    val colorScheme = if (appTheme == AppTheme.MONET) {
        MonetColorScheme(context)
    } else {
        colorSchemes.getOrDefault(appTheme, DefaultColorScheme)
    }
    return colorScheme.getColorScheme(
        isDark = isDark,
        isAmoled = isAmoled,
        overrideDarkSurfaceContainers = appTheme != AppTheme.MONET,
    )
}

/**
 * Applies the branded theme's surface alpha tokens to the color scheme.
 *
 * Glassmorphic themes (Ephyra) use reduced alpha on surface and container
 * colors to create a frosted-glass layering effect. Themes with alpha = 1.0
 * (Nagare, Atolla, defaults) pass through unchanged.
 *
 * Every surface role that can back a piece of UI is covered, including
 * [ColorScheme.surfaceBright] and [ColorScheme.surfaceDim]. Those two back
 * elevated surfaces (menus, dialogs, elevated cards); leaving them opaque while
 * `surface`/`surfaceContainer*` are translucent made the glass theme render
 * those surfaces as solid panels — the one place the frosted effect broke.
 */
internal fun ColorScheme.applyBrandedAlpha(config: BrandedThemeConfig): ColorScheme {
    if (config.surfaceAlpha >= 1.0f && config.containerAlpha >= 1.0f) return this
    return copy(
        surface = surface.copy(alpha = config.surfaceAlpha),
        surfaceVariant = surfaceVariant.copy(alpha = config.surfaceAlpha),
        surfaceBright = surfaceBright.copy(alpha = config.containerAlpha),
        surfaceDim = surfaceDim.copy(alpha = config.containerAlpha),
        surfaceContainerLowest = surfaceContainerLowest.copy(alpha = config.containerAlpha),
        surfaceContainerLow = surfaceContainerLow.copy(alpha = config.containerAlpha),
        surfaceContainer = surfaceContainer.copy(alpha = config.containerAlpha),
        surfaceContainerHigh = surfaceContainerHigh.copy(alpha = config.containerAlpha),
        surfaceContainerHighest = surfaceContainerHighest.copy(alpha = config.containerAlpha),
    )
}

/**
 * Builds a [Typography] that respects the branded theme's font weight tokens.
 *
 * Each branded theme can customize:
 * - **headingWeight**: Applied to display, headline, and title styles.
 *   Ephyra uses SemiBold for modern clarity through glass, Nagare uses
 *   Medium for understated zen elegance, Atolla uses Bold for authority.
 * - **bodyWeight**: Applied to body and label styles. Most themes use Normal;
 *   Atolla uses Medium for increased readability in dense layouts.
 *
 * Non-branded themes (headingWeight=SemiBold, bodyWeight=Normal) match the
 * default Material 3 typography, so there is no visual change.
 */
private fun buildBrandedTypography(config: BrandedThemeConfig): Typography {
    val defaults = Typography()
    val hw = config.headingWeight
    val bw = config.bodyWeight
    // Skip customization when weights match M3 defaults
    if (hw == FontWeight.SemiBold && bw == FontWeight.Normal) return defaults
    return Typography(
        displayLarge = defaults.displayLarge.copy(fontWeight = hw),
        displayMedium = defaults.displayMedium.copy(fontWeight = hw),
        displaySmall = defaults.displaySmall.copy(fontWeight = hw),
        headlineLarge = defaults.headlineLarge.copy(fontWeight = hw),
        headlineMedium = defaults.headlineMedium.copy(fontWeight = hw),
        headlineSmall = defaults.headlineSmall.copy(fontWeight = hw),
        titleLarge = defaults.titleLarge.copy(fontWeight = hw),
        titleMedium = defaults.titleMedium.copy(fontWeight = hw),
        titleSmall = defaults.titleSmall.copy(fontWeight = hw),
        bodyLarge = defaults.bodyLarge.copy(fontWeight = bw),
        bodyMedium = defaults.bodyMedium.copy(fontWeight = bw),
        bodySmall = defaults.bodySmall.copy(fontWeight = bw),
        labelLarge = defaults.labelLarge.copy(fontWeight = bw),
        labelMedium = defaults.labelMedium.copy(fontWeight = bw),
        labelSmall = defaults.labelSmall.copy(fontWeight = bw),
    )
}

/**
 * Returns the [BrandedThemeConfig] for the given [AppTheme].
 *
 * Only branded themes (Ephyra, Nagare, Atolla) have custom configs.
 * All other themes use the default config which preserves the existing
 * Ephyra shape system.
 */
private fun getBrandedThemeConfig(appTheme: AppTheme): BrandedThemeConfig = when (appTheme) {
    AppTheme.EPHYRA -> EphyraThemeConfig
    AppTheme.NAGARE -> NagareThemeConfig
    AppTheme.ATOLLA -> AtollaThemeConfig
    else -> BrandedThemeConfig() // Default — uses EphyraShapes radii
}

private val colorSchemes: Map<AppTheme, BaseColorScheme> = mapOf(
    AppTheme.DEFAULT to DefaultColorScheme,
    AppTheme.CATPPUCCIN to CatppuccinColorScheme,
    AppTheme.GREEN_APPLE to GreenAppleColorScheme,
    AppTheme.LAVENDER to LavenderColorScheme,
    AppTheme.MIDNIGHT_DUSK to MidnightDuskColorScheme,
    AppTheme.MONOCHROME to MonochromeColorScheme,
    AppTheme.NORD to NordColorScheme,
    AppTheme.STRAWBERRY_DAIQUIRI to StrawberryColorScheme,
    AppTheme.TAKO to TakoColorScheme,
    AppTheme.TEALTURQUOISE to TealTurqoiseColorScheme,
    AppTheme.TIDAL_WAVE to TidalWaveColorScheme,
    AppTheme.YINYANG to YinYangColorScheme,
    AppTheme.YOTSUBA to YotsubaColorScheme,
    AppTheme.EPHYRA to EphyraColorScheme,
    AppTheme.NAGARE to NagareColorScheme,
    AppTheme.ATOLLA to AtollaColorScheme,
)
