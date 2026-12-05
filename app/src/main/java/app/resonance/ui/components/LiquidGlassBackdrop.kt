package app.resonance.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Holds the shared graphics layer and root coordinates for real-time AGSL Liquid Glass
 * backdrop refraction on Android 13+ (API 33+).
 */
class LiquidGlassState internal constructor(
    internal val backdropLayer: GraphicsLayer
) {
    internal var sourceOriginInRoot by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberLiquidGlassState(): LiquidGlassState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { LiquidGlassState(layer) }
}

fun Modifier.liquidGlassSource(state: LiquidGlassState): Modifier =
    this
        .onGloballyPositioned { coords ->
            state.sourceOriginInRoot = coords.positionInRoot()
        }
        .drawWithContent {
            state.backdropLayer.record {
                this@drawWithContent.drawContent()
            }
            drawLayer(state.backdropLayer)
        }

@Composable
fun LiquidGlassBackdropLayer(
    state: LiquidGlassState,
    cornerRadius: Dp,
    blurRadiusDp: Int,
    darkTheme: Boolean,
    tintColor: Color,
    modifier: Modifier = Modifier
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return

    val density = LocalDensity.current
    val dockLayer = rememberGraphicsLayer()
    var dockOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    val shader = remember { LiquidGlassApi33.createShader() }

    val cornerPx = with(density) { cornerRadius.toPx() }
    val refractionHeightPx = with(density) { 16.dp.toPx() }
    val refractionAmountPx = with(density) { 26.dp.toPx() }
    val dispersionPx = with(density) { 3.5.dp.toPx() }
    // Keep blur subtle in Liquid Glass so refracted shapes remain crisp and glassy.
    val effectiveBlurPx = with(density) { (blurRadiusDp * 0.35f).coerceIn(3f, 16f).dp.toPx() }
    val vibrancy = if (darkTheme) 1.28f else 1.18f
    val specularAlpha = if (darkTheme) 0.42f else 0.72f

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                dockOriginInRoot = coords.positionInRoot()
            }
            .drawWithContent {
                val widthInt = size.width.roundToInt()
                val heightInt = size.height.roundToInt()
                if (widthInt > 0 && heightInt > 0) {
                    val dx = -(dockOriginInRoot.x - state.sourceOriginInRoot.x)
                    val dy = -(dockOriginInRoot.y - state.sourceOriginInRoot.y)
                    dockLayer.renderEffect = LiquidGlassApi33.buildEffect(
                        shader = shader,
                        width = size.width,
                        height = size.height,
                        cornerRadiusPx = cornerPx,
                        refractionHeightPx = refractionHeightPx,
                        refractionAmountPx = refractionAmountPx,
                        dispersionPx = dispersionPx,
                        blurPx = effectiveBlurPx,
                        tintColor = tintColor,
                        vibrancy = vibrancy,
                        specularAlpha = specularAlpha
                    ).asComposeRenderEffect()
                    dockLayer.record(size = IntSize(widthInt, heightInt)) {
                        translate(dx, dy) {
                            drawLayer(state.backdropLayer)
                        }
                    }
                    drawLayer(dockLayer)
                }
            }
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object LiquidGlassApi33 {
    fun createShader(): RuntimeShader = RuntimeShader(LIQUID_GLASS_AGSL)

    fun buildEffect(
        shader: RuntimeShader,
        width: Float,
        height: Float,
        cornerRadiusPx: Float,
        refractionHeightPx: Float,
        refractionAmountPx: Float,
        dispersionPx: Float,
        blurPx: Float,
        tintColor: Color,
        vibrancy: Float,
        specularAlpha: Float
    ): RenderEffect {
        shader.setFloatUniform("resolution", width, height)
        shader.setFloatUniform("cornerRadius", cornerRadiusPx)
        shader.setFloatUniform("refractionHeight", refractionHeightPx)
        shader.setFloatUniform("refractionAmount", refractionAmountPx)
        shader.setFloatUniform("dispersion", dispersionPx)
        shader.setFloatUniform(
            "tintColor",
            tintColor.red,
            tintColor.green,
            tintColor.blue,
            tintColor.alpha
        )
        shader.setFloatUniform("vibrancy", vibrancy)
        shader.setFloatUniform("specularAlpha", specularAlpha)

        val lensEffect = RenderEffect.createRuntimeShaderEffect(shader, "content")
        return if (blurPx >= 1f) {
            val blurEffect = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
            RenderEffect.createChainEffect(lensEffect, blurEffect)
        } else {
            lensEffect
        }
    }

    private const val LIQUID_GLASS_AGSL = """
        uniform shader content;
        uniform float2 resolution;
        uniform float cornerRadius;
        uniform float refractionHeight;
        uniform float refractionAmount;
        uniform float dispersion;
        uniform float4 tintColor;
        uniform float vibrancy;
        uniform float specularAlpha;

        float sdRoundedBox(float2 p, float2 b, float r) {
            float2 q = abs(p) - b + float2(r);
            return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
        }

        float2 sdNormal(float2 p, float2 b, float r) {
            float eps = 1.5;
            float dx = sdRoundedBox(p + float2(eps, 0.0), b, r) - sdRoundedBox(p - float2(eps, 0.0), b, r);
            float dy = sdRoundedBox(p + float2(0.0, eps), b, r) - sdRoundedBox(p - float2(0.0, eps), b, r);
            float2 g = float2(dx, dy);
            float len = length(g);
            return len > 0.0001 ? g / len : float2(0.0, 0.0);
        }

        half4 sampleContent(float2 coord) {
            float2 clamped = clamp(coord, float2(1.0), resolution - float2(1.0));
            return content.eval(clamped);
        }

        half4 main(float2 fragCoord) {
            float2 halfSize = resolution * 0.5;
            float r = min(cornerRadius, min(halfSize.x, halfSize.y));
            float2 p = fragCoord - halfSize;
            float sd = sdRoundedBox(p, halfSize, r);

            float depth = clamp(-sd / max(refractionHeight, 1.0), 0.0, 1.0);
            float bezelCurve = (1.0 - depth) * (1.0 - depth);
            float2 normal = sdNormal(p, halfSize, r);

            float2 baseOffset = -normal * refractionAmount * bezelCurve;
            float2 dispOffset = normal * dispersion * bezelCurve;

            half4 cR = sampleContent(fragCoord + baseOffset + dispOffset);
            half4 cG = sampleContent(fragCoord + baseOffset);
            half4 cB = sampleContent(fragCoord + baseOffset - dispOffset);
            float3 rgb = float3(cR.r, cG.g, cB.b);

            float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
            rgb = clamp(mix(float3(luma), rgb, vibrancy), 0.0, 1.0);
            rgb = mix(rgb, tintColor.rgb, tintColor.a);

            float rimMask = smoothstep(2.5, 0.0, abs(sd + 1.0));
            float lightAngle = clamp(0.60 - normal.y * 0.45 - normal.x * 0.15, 0.15, 1.0);
            rgb += float3(rimMask * lightAngle * specularAlpha);

            return half4(clamp(rgb, 0.0, 1.0), 1.0);
        }
    """
}
