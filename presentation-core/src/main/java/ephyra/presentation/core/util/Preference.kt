package ephyra.presentation.core.util

import androidx.compose.ui.state.ToggleableState
import ephyra.core.common.preference.CheckboxState

fun <T> CheckboxState.TriState<T>.asToggleableState(): ToggleableState {
    return when (this) {
        is CheckboxState.TriState.Include -> ToggleableState.On
        is CheckboxState.TriState.Exclude -> ToggleableState.Indeterminate
        is CheckboxState.TriState.None -> ToggleableState.Off
    }
}
