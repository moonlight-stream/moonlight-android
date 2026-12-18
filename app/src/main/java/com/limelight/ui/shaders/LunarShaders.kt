package com.limelight.ui.shaders

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.limelight.ui.theme.LocalLunarAccessibility
import com.limelight.ui.theme.LocalLunarPalette

/**
 * AGSL procedural shader library with graceful fallbacks below Android 13 (API 33)
 * and when reduced-transparency or reduced-effects accessibility options are active.
 */
object LunarShaders {
    private const val FROSTED_SURFACE_AGSL = """
        uniform float2 uSize;
        uniform float4 uBaseColor;
        uniform float4 uHighlightColor;
        uniform float uActive;

        float hash(float2 p) {
            return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453123);
        }

        half4 main(float2 fragCoord) {
            float2 uv = fragCoord / max(uSize, float2(1.0, 1.0));
            float grain = (hash(fragCoord) - 0.5) * 0.022;
            float topRim = smoothstep(0.35, 0.0, uv.y) * 0.14;
            float activeGlow = uActive * (1.0 - distance(uv, float2(0.5, 0.5)) * 1.15) * 0.24;
            float3 rgb = mix(uBaseColor.rgb, uHighlightColor.rgb, clamp(topRim + max(activeGlow, 0.0), 0.0, 0.65));
            rgb += grain;
            return half4(half3(rgb), half(uBaseColor.a));
        }
    """

    private const val TOUCH_ILLUMINATION_AGSL = """
        uniform float2 uSize;
        uniform float2 uTouchPos;
        uniform float4 uGlowColor;
        uniform float uIntensity;

        half4 main(float2 fragCoord) {
            float2 uv = fragCoord / max(uSize, float2(1.0, 1.0));
            float2 touchUv = uTouchPos / max(uSize, float2(1.0, 1.0));
            float d = distance(uv, touchUv);
            float halo = exp(-d * 4.5) * uIntensity;
            return half4(half3(uGlowColor.rgb), half(clamp(halo * uGlowColor.a, 0.0, 0.85)));
        }
    """

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createFrostedSurfaceShader(): RuntimeShader = RuntimeShader(FROSTED_SURFACE_AGSL)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createTouchIlluminationShader(): RuntimeShader = RuntimeShader(TOUCH_ILLUMINATION_AGSL)
}

/**
 * Draws a precision Lunar glass/graphite surface with directional edge illumination.
 * Uses AGSL on API 33+ when adaptive shaders are enabled; falls back cleanly on older devices.
 */
@Composable
fun Modifier.lunarGlassSurface(
    cornerRadius: Dp = 18.dp,
    active: Boolean = false,
): Modifier {
    val palette = LocalLunarPalette.current
    val a11y = LocalLunarAccessibility.current
    val useAgsl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        a11y.adaptiveShadersEnabled &&
        !a11y.reducedTransparency

    val shader = remember(useAgsl) {
        if (useAgsl && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LunarShaders.createFrostedSurfaceShader()
        } else {
            null
        }
    }

    return this.drawBehind {
        val radiusPx = cornerRadius.toPx()
        val base = if (a11y.reducedTransparency) palette.surfaceElevated else palette.surfaceGlass

        if (shader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shader.setFloatUniform("uSize", size.width, size.height)
            shader.setFloatUniform("uBaseColor", base.red, base.green, base.blue, base.alpha)
            shader.setFloatUniform(
                "uHighlightColor",
                palette.lunarAccent.red,
                palette.lunarAccent.green,
                palette.lunarAccent.blue,
                1f,
            )
            shader.setFloatUniform("uActive", if (active) 1f else 0f)
            drawRoundRect(
                brush = ShaderBrush(shader),
                cornerRadius = CornerRadius(radiusPx, radiusPx),
            )
        } else {
            val fallbackBrush = Brush.verticalGradient(
                colors = listOf(
                    base.copy(alpha = (base.alpha + 0.08f).coerceAtMost(1f)),
                    base,
                ),
            )
            drawRoundRect(
                brush = fallbackBrush,
                cornerRadius = CornerRadius(radiusPx, radiusPx),
            )
        }

        // Precision 1dp directional rim highlight
        val rimBrush = Brush.linearGradient(
            colors = listOf(
                if (active) palette.lunarAccent.copy(alpha = 0.75f) else palette.silverHighlight.copy(alpha = 0.28f),
                palette.hairline,
            ),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        drawRoundRect(
            brush = rimBrush,
            cornerRadius = CornerRadius(radiusPx, radiusPx),
            style = Stroke(width = 1.dp.toPx()),
        )
    }
}
