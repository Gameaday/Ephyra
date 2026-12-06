package ephyra.presentation.core.util

import androidx.compose.runtime.compositionLocalOf
import ephyra.core.common.core.security.PrivacyPreferences

val LocalPrivacyPreferences = compositionLocalOf<PrivacyPreferences> {
    error("No PrivacyPreferences provided")
}
