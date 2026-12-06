package app.resonance.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.sin

/**
 * A print-style halftone veil. Dots grow from a sparse top into a dense,
 * page-coloured base at the bottom, so sharp artwork settles into the
 * interface without a blur.
 */
@Composable
fun HalftoneVeil(
    color: Color,
    modifier: Modifier = Modifier,
    cell: Dp = 5.dp,
    maxRadius: Dp = 2.dp,
    startFraction: Float = 0.28f,
    maxAlpha: Float = 0.9f
) {
    Canvas(modifier = modifier) {
        val spacing = cell.toPx()
        if (spacing <= 0f || size.width <= 0f || size.height <= 0f) return@Canvas
        val radius = maxRadius.toPx()
        val span = (1f - startFraction).coerceAtLeast(0.01f)
        var row = 0
        var y = 0f
        while (y <= size.height + spacing) {
            val progress = ((y / size.height - startFraction) / span).coerceIn(0f, 1f)
            if (progress > 0f) {
                val stagger = if (row % 2 == 0) 0f else spacing / 2f
                var x = -spacing + stagger
                while (x <= size.width + spacing) {
                    val wave = (sin(x * 0.07f + y * 0.11f) + 1f) * 0.5f
                    val dot = radius * progress * (0.35f + 0.65f * wave)
                    if (dot > 0.1f) {
                        drawCircle(
                            color = color.copy(alpha = maxAlpha * progress * (0.35f + 0.65f * wave)),
                            radius = dot,
                            center = Offset(x, y)
                        )
                    }
                    x += spacing
                }
            }
            row++
            y += spacing
        }
    }
}
