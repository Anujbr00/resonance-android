package app.resonance.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Physical feedback for custom controls: a small press-in scale and a slight
 * lift under a pointer. Material buttons already paint a ripple; this adds the
 * visible response around it that plain clickables miss.
 */
@Composable
fun Modifier.pressFeedback(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.96f,
    hoverScale: Float = 1.015f
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val hovered by interactionSource.collectIsHoveredAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> pressedScale
            hovered -> hoverScale
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 900f),
        label = "press-feedback"
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Full-shape press highlight. Material's ripple grows as a circle from the
 * touch point, which reads as a stray dot inside pills and circular buttons.
 * This tints the control's own clipped shape instead, so the feedback always
 * matches the button silhouette.
 */
@Composable
fun Modifier.pressTint(
    interactionSource: MutableInteractionSource,
    color: Color,
    maxAlpha: Float = 0.12f
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val alpha by animateFloatAsState(
        targetValue = if (pressed) maxAlpha else 0f,
        animationSpec = tween(durationMillis = 90),
        label = "press-tint"
    )
    return drawWithContent {
        if (alpha > 0f) {
            drawRect(color = color.copy(alpha = color.alpha * alpha))
        }
        drawContent()
    }
}
