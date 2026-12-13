package ephyra.presentation.core.components.material

import androidx.annotation.IntRange
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.RangeSliderColors
import androidx.compose.material3.RangeSliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlin.math.roundToInt

/**
 * A two-thumb range slider over an [IntRange], the range analogue of [Slider].
 * Both thumbs report through a single [onValueChange] with the new inclusive range.
 */
@Composable
fun RangeSlider(
    value: IntRange,
    onValueChange: (IntRange) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: IntProgression = 0..1,
    @IntRange(from = 0) steps: Int = with(valueRange) { (last - first) - 1 },
    onValueChangeFinished: (() -> Unit)? = null,
    colors: RangeSliderColors = RangeSliderDefaults.colors(),
) {
    RangeSlider(
        value = value.first.toFloat()..value.last.toFloat(),
        onValueChange = { onValueChange(it.start.roundToInt()..it.endInclusive.roundToInt()) },
        modifier = modifier,
        enabled = enabled,
        valueRange = with(valueRange) { first.toFloat()..last.toFloat() },
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        colors = colors,
    )
}
