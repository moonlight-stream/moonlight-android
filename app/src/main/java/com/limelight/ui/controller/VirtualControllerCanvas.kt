package com.limelight.ui.controller

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.limelight.rust.ComponentKind
import com.limelight.rust.ComponentShape
import com.limelight.rust.ControllerMaterialPreset
import com.limelight.rust.ControllerProfileSpec
import com.limelight.rust.VirtualComponentSpec
import com.limelight.ui.theme.LocalLunarAccessibility
import com.limelight.ui.theme.LocalLunarPalette
import kotlin.math.hypot
import kotlin.math.min

@Immutable
data class ControllerVisualState(
    val activeComponentIds: Set<String> = emptySet(),
    val toggledComponentIds: Set<String> = emptySet(),
    val stickOffsets: Map<String, Offset> = emptyMap(),
    val sliderValues: Map<String, Float> = emptyMap(),
)

sealed interface ControllerTouchEvent {
    val componentId: String

    data class Down(val pointerId: Int, override val componentId: String, val normX: Float, val normY: Float) : ControllerTouchEvent
    data class Move(val pointerId: Int, override val componentId: String, val normX: Float, val normY: Float, val deltaX: Float, val deltaY: Float) : ControllerTouchEvent
    data class Up(val pointerId: Int, override val componentId: String, val normX: Float, val normY: Float) : ControllerTouchEvent
}

@Composable
fun VirtualControllerCanvas(
    profile: ControllerProfileSpec,
    materialPreset: ControllerMaterialPreset,
    opacity: Float,
    modifier: Modifier = Modifier,
    selectedComponentId: String? = null,
    onTouchEvent: (ControllerTouchEvent) -> Unit = {},
) {
    val palette = LocalLunarPalette.current
    val a11y = LocalLunarAccessibility.current
    val haptics = LocalHapticFeedback.current
    val latestOnTouch by rememberUpdatedState(onTouchEvent)

    val activePointers = remember { mutableStateMapOf<PointerId, String>() }
    val pointerLastPos = remember { mutableStateMapOf<PointerId, Offset>() }
    val toggledSet = remember { mutableStateMapOf<String, Boolean>() }
    val stickOffsets = remember { mutableStateMapOf<String, Offset>() }

    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
    }

    val effectiveAlpha = if (a11y.reducedTransparency) opacity.coerceAtLeast(0.88f) else opacity.coerceIn(0.15f, 1.0f)

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .semantics {
                contentDescription = "Virtual controller ${profile.name} with ${profile.components.size} controls"
            }
            .pointerInput(profile, a11y.leftHandedLayout) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)

                        for (change in event.changes) {
                            val normX = (change.position.x / w).coerceIn(0f, 1f)
                            val normY = (change.position.y / h).coerceIn(0f, 1f)
                            val pid = change.id.value.toInt()

                            if (change.pressed && !change.previousPressed) {
                                val hit = hitTestComponent(profile.components, normX, normY, w, h, a11y.leftHandedLayout)
                                if (hit != null) {
                                    activePointers[change.id] = hit.id
                                    pointerLastPos[change.id] = Offset(normX, normY)
                                    if (hit.isToggle) {
                                        toggledSet[hit.id] = !(toggledSet[hit.id] ?: false)
                                    }
                                    if (hit.kind == ComponentKind.AnalogJoystick || hit.kind == ComponentKind.KeyboardJoystick) {
                                        stickOffsets[hit.id] = computeStickVisualOffset(hit, normX, normY, w, h, a11y.leftHandedLayout)
                                    }
                                    if (hit.hapticFeedback && a11y.hapticStrength > 0.05f) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    latestOnTouch(ControllerTouchEvent.Down(pid, hit.id, normX, normY))
                                    change.consume()
                                }
                            } else if (change.pressed && change.previousPressed) {
                                val compId = activePointers[change.id]
                                if (compId != null) {
                                    val prev = pointerLastPos[change.id] ?: Offset(normX, normY)
                                    pointerLastPos[change.id] = Offset(normX, normY)
                                    val comp = profile.components.find { it.id == compId }
                                    if (comp != null && (comp.kind == ComponentKind.AnalogJoystick || comp.kind == ComponentKind.KeyboardJoystick)) {
                                        stickOffsets[comp.id] = computeStickVisualOffset(comp, normX, normY, w, h, a11y.leftHandedLayout)
                                    }
                                    latestOnTouch(
                                        ControllerTouchEvent.Move(
                                            pointerId = pid,
                                            componentId = compId,
                                            normX = normX,
                                            normY = normY,
                                            deltaX = (normX - prev.x) * w,
                                            deltaY = (normY - prev.y) * h,
                                        )
                                    )
                                    change.consume()
                                }
                            } else if (!change.pressed && change.previousPressed) {
                                val compId = activePointers.remove(change.id)
                                pointerLastPos.remove(change.id)
                                if (compId != null) {
                                    stickOffsets.remove(compId)
                                    latestOnTouch(ControllerTouchEvent.Up(pid, compId, normX, normY))
                                    change.consume()
                                }
                            }
                        }
                    }
                }
            },
    ) {
        val activeIds = activePointers.values.toSet()
        for (comp in profile.components) {
            val isPressed = comp.id in activeIds
            val isToggled = toggledSet[comp.id] == true
            val isSelected = comp.id == selectedComponentId
            val stickOffset = stickOffsets[comp.id] ?: Offset.Zero

            drawVirtualComponent(
                comp = comp,
                leftHanded = a11y.leftHandedLayout,
                material = materialPreset,
                alpha = effectiveAlpha,
                isPressed = isPressed,
                isToggled = isToggled,
                isSelected = isSelected,
                stickOffset = stickOffset,
                accentColor = palette.lunarAccent,
                silverColor = palette.silverHighlight,
                textPaint = textPaint,
            )
        }
    }
}

private fun componentPixelSize(
    comp: VirtualComponentSpec,
    canvasWidth: Float,
    canvasHeight: Float,
): Pair<Float, Float> {
    val rawW = comp.width * canvasWidth
    val rawH = comp.height * canvasHeight
    return when {
        comp.kind == ComponentKind.AnalogJoystick ||
            comp.kind == ComponentKind.KeyboardJoystick ||
            comp.kind == ComponentKind.DirectionalPad ||
            comp.shape == ComponentShape.Circle ||
            comp.shape == ComponentShape.Diamond -> {
            val side = min(rawW, rawH).coerceAtLeast(36f)
            side to side
        }
        comp.kind == ComponentKind.Touchpad -> rawW to rawH
        else -> {
            val w = rawW.coerceAtLeast(48f)
            val h = rawH.coerceAtMost(w * 0.72f).coerceAtLeast(34f)
            w to h
        }
    }
}

private fun hitTestComponent(
    components: List<VirtualComponentSpec>,
    normX: Float,
    normY: Float,
    canvasWidth: Float,
    canvasHeight: Float,
    leftHanded: Boolean,
): VirtualComponentSpec? {
    val px = normX * canvasWidth
    val py = normY * canvasHeight
    for (i in components.indices.reversed()) {
        val c = components[i]
        val cx = (if (leftHanded) 1f - c.x else c.x) * canvasWidth
        val cy = c.y * canvasHeight
        val (w, h) = componentPixelSize(c, canvasWidth, canvasHeight)
        if (kotlin.math.abs(px - cx) <= w * 0.5f &&
            kotlin.math.abs(py - cy) <= h * 0.5f
        ) {
            return c
        }
    }
    return null
}

private fun computeStickVisualOffset(
    comp: VirtualComponentSpec,
    normX: Float,
    normY: Float,
    canvasWidth: Float,
    canvasHeight: Float,
    leftHanded: Boolean,
): Offset {
    val cx = (if (leftHanded) 1f - comp.x else comp.x) * canvasWidth
    val cy = comp.y * canvasHeight
    val (w, h) = componentPixelSize(comp, canvasWidth, canvasHeight)
    val rx = (w * 0.5f).coerceAtLeast(1f)
    val ry = (h * 0.5f).coerceAtLeast(1f)
    var dx = (normX * canvasWidth - cx) / rx
    var dy = (normY * canvasHeight - cy) / ry
    val mag = hypot(dx, dy)
    if (mag > 1f) {
        dx /= mag
        dy /= mag
    }
    return Offset(dx, dy)
}

private fun DrawScope.drawVirtualComponent(
    comp: VirtualComponentSpec,
    leftHanded: Boolean,
    material: ControllerMaterialPreset,
    alpha: Float,
    isPressed: Boolean,
    isToggled: Boolean,
    isSelected: Boolean,
    stickOffset: Offset,
    accentColor: Color,
    silverColor: Color,
    textPaint: Paint,
) {
    val cx = (if (leftHanded) 1f - comp.x else comp.x) * size.width
    val cy = comp.y * size.height
    val (w, h) = componentPixelSize(comp, size.width, size.height)
    val active = isPressed || isToggled
    val scale = if (isPressed) 0.94f else 1.0f
    val sw = w * scale
    val sh = h * scale
    val topLeft = Offset(cx - sw * 0.5f, cy - sh * 0.5f)

    val (fillColor, borderColor) = when (material) {
        ControllerMaterialPreset.Minimal -> Color(0x44161B24) to silverColor.copy(alpha = 0.45f)
        ControllerMaterialPreset.FrostedGlass -> Color(0x88212838) to silverColor.copy(alpha = 0.55f)
        ControllerMaterialPreset.Graphite -> Color(0xCC181C26) to Color(0x66DCE2EE)
        ControllerMaterialPreset.Transparent -> Color(0x2610141D) to silverColor.copy(alpha = 0.35f)
        ControllerMaterialPreset.Oled -> Color(0xE605070B) to silverColor.copy(alpha = 0.38f)
        ControllerMaterialPreset.Custom -> Color(0x99202738) to accentColor.copy(alpha = 0.6f)
    }

    val effectiveFill = if (active) accentColor.copy(alpha = (alpha * 0.45f).coerceIn(0.25f, 0.85f)) else fillColor.copy(alpha = fillColor.alpha * alpha)
    val effectiveBorder = if (isSelected) Color(0xFFFFD166) else if (active) accentColor else borderColor.copy(alpha = borderColor.alpha * alpha)

    when (comp.kind) {
        ComponentKind.AnalogJoystick, ComponentKind.KeyboardJoystick -> {
            val radius = min(sw, sh) * 0.5f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(effectiveFill.copy(alpha = effectiveFill.alpha * 0.6f), effectiveFill),
                    center = Offset(cx, cy),
                    radius = radius,
                ),
                radius = radius,
                center = Offset(cx, cy),
            )
            drawCircle(
                color = effectiveBorder,
                radius = radius,
                center = Offset(cx, cy),
                style = Stroke(width = if (active) 2.5f else 1.5f),
            )
            // Inner thumb cap with displacement
            val thumbTravel = radius * 0.48f
            val thumbCenter = Offset(cx + stickOffset.x * thumbTravel, cy + stickOffset.y * thumbTravel)
            val thumbRadius = radius * 0.44f
            drawCircle(
                color = if (active) accentColor.copy(alpha = 0.85f) else silverColor.copy(alpha = 0.32f * alpha),
                radius = thumbRadius,
                center = thumbCenter,
            )
            drawCircle(
                color = silverColor.copy(alpha = 0.7f * alpha),
                radius = thumbRadius,
                center = thumbCenter,
                style = Stroke(width = 1.5f),
            )
        }
        else -> {
            when (comp.shape) {
                ComponentShape.Circle -> {
                    val r = min(sw, sh) * 0.5f
                    drawCircle(color = effectiveFill, radius = r, center = Offset(cx, cy))
                    drawCircle(
                        color = effectiveBorder,
                        radius = r,
                        center = Offset(cx, cy),
                        style = Stroke(width = if (active || isSelected) 2.5f else 1.4f),
                    )
                }
                ComponentShape.Capsule -> {
                    val r = min(sw, sh) * 0.5f
                    drawRoundRect(
                        color = effectiveFill,
                        topLeft = topLeft,
                        size = Size(sw, sh),
                        cornerRadius = CornerRadius(r, r),
                    )
                    drawRoundRect(
                        color = effectiveBorder,
                        topLeft = topLeft,
                        size = Size(sw, sh),
                        cornerRadius = CornerRadius(r, r),
                        style = Stroke(width = if (active || isSelected) 2.5f else 1.4f),
                    )
                }
                ComponentShape.RoundedRect -> {
                    val r = min(sw, sh) * 0.22f
                    drawRoundRect(
                        color = effectiveFill,
                        topLeft = topLeft,
                        size = Size(sw, sh),
                        cornerRadius = CornerRadius(r, r),
                    )
                    drawRoundRect(
                        color = effectiveBorder,
                        topLeft = topLeft,
                        size = Size(sw, sh),
                        cornerRadius = CornerRadius(r, r),
                        style = Stroke(width = if (active || isSelected) 2.5f else 1.4f),
                    )
                }
                ComponentShape.Diamond -> {
                    val path = Path().apply {
                        moveTo(cx, cy - sh * 0.5f)
                        lineTo(cx + sw * 0.5f, cy)
                        lineTo(cx, cy + sh * 0.5f)
                        lineTo(cx - sw * 0.5f, cy)
                        close()
                    }
                    drawPath(path, color = effectiveFill)
                    drawPath(path, color = effectiveBorder, style = Stroke(width = if (active || isSelected) 2.5f else 1.4f))
                }
            }

            // Color-independent toggle indicator dot
            if (comp.isToggle) {
                drawCircle(
                    color = if (isToggled) Color(0xFF6BCB9E) else silverColor.copy(alpha = 0.4f),
                    radius = 4.5f,
                    center = Offset(cx, cy + sh * 0.28f),
                )
            }
        }
    }

    if (comp.label.isNotEmpty() && comp.kind != ComponentKind.AnalogJoystick) {
        textPaint.color = silverColor.copy(alpha = (0.95f * alpha).coerceIn(0.4f, 1f)).toArgb()
        textPaint.textSize = (min(sw, sh) * 0.30f).coerceIn(20f, 42f)
        drawContext.canvas.nativeCanvas.drawText(
            comp.label,
            cx,
            cy + textPaint.textSize * 0.35f,
            textPaint,
        )
    }
}
