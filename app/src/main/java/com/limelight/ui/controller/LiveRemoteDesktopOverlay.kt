package com.limelight.ui.controller

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.input.KeyboardPacket
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.ui.shaders.lunarGlassSurface
import com.limelight.ui.theme.LocalLunarPalette
import com.limelight.ui.theme.LunarAppearance
import com.limelight.ui.theme.MoonlightLunarTheme
import kotlin.math.roundToInt

/**
 * Live Remote Desktop overlay mounted inside `Game.java` over the live Sunshine Desktop stream.
 *
 * Provides:
 * - Fullscreen relative touchpad (drag to move pointer, tap to left-click)
 * - Dedicated LMB / MMB / RMB mouse buttons (supports click-and-drag hold)
 * - Dedicated vertical Scroll ▲ / ▼ buttons
 * - Modifier keys (Ctrl, Shift, Alt, Win) + desktop shortcuts (Esc, Alt+Tab, Ctrl+C, Ctrl+V)
 * - Android software keyboard invocation (`KB`)
 * - Adjustable pointer sensitivity and collapsible top-left orb
 */
@Composable
fun LiveRemoteDesktopOverlay(
    connProvider: () -> NvConnection?,
    onToggleKeyboard: () -> Unit,
    onDisconnect: () -> Unit,
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var sensitivity by remember { mutableFloatStateOf(1.35f) }

    var ctrlHeld by remember { mutableStateOf(false) }
    var shiftHeld by remember { mutableStateOf(false) }
    var altHeld by remember { mutableStateOf(false) }
    var winHeld by remember { mutableStateOf(false) }

    fun currentMods(): Byte {
        var m = 0
        if (shiftHeld) m = m or KeyboardPacket.MODIFIER_SHIFT.toInt()
        if (ctrlHeld) m = m or KeyboardPacket.MODIFIER_CTRL.toInt()
        if (altHeld) m = m or KeyboardPacket.MODIFIER_ALT.toInt()
        if (winHeld) m = m or KeyboardPacket.MODIFIER_META.toInt()
        return m.toByte()
    }

    fun releaseAllDesktopInputs() {
        val c = connProvider()
        if (ctrlHeld) {
            c?.sendKeyboardInput((0x8000 or 0xA2).toShort(), KeyboardPacket.KEY_UP, 0, 0)
            ctrlHeld = false
        }
        if (shiftHeld) {
            c?.sendKeyboardInput((0x8000 or 0xA0).toShort(), KeyboardPacket.KEY_UP, 0, 0)
            shiftHeld = false
        }
        if (altHeld) {
            c?.sendKeyboardInput((0x8000 or 0xA4).toShort(), KeyboardPacket.KEY_UP, 0, 0)
            altHeld = false
        }
        if (winHeld) {
            c?.sendKeyboardInput((0x8000 or 0x5B).toShort(), KeyboardPacket.KEY_UP, 0, 0)
            winHeld = false
        }
        c?.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT)
        c?.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT)
        c?.sendMouseButtonUp(MouseButtonPacket.BUTTON_MIDDLE)
    }

    fun sendShortcut(vararg vks: Int) {
        val c = connProvider() ?: return
        for (vk in vks) {
            c.sendKeyboardInput((0x8000 or vk).toShort(), KeyboardPacket.KEY_DOWN, currentMods(), 0)
        }
        for (vk in vks.reversed()) {
            c.sendKeyboardInput((0x8000 or vk).toShort(), KeyboardPacket.KEY_UP, currentMods(), 0)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            releaseAllDesktopInputs()
        }
    }

    MoonlightLunarTheme(appearance = LunarAppearance.Dark) {
        val palette = LocalLunarPalette.current

        Box(modifier = Modifier.fillMaxSize()) {
            // 1. Fullscreen Precision Touchpad Layer (when controls are visible)
            if (controlsVisible) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(sensitivity) {
                            detectTapGestures(
                                onTap = {
                                    connProvider()?.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT)
                                    connProvider()?.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT)
                                },
                                onDoubleTap = {
                                    val c = connProvider() ?: return@detectTapGestures
                                    c.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT)
                                    c.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT)
                                    c.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT)
                                    c.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT)
                                },
                                onLongPress = {
                                    connProvider()?.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT)
                                    connProvider()?.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT)
                                },
                            )
                        }
                        .pointerInput(sensitivity) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val dx = (dragAmount.x * sensitivity).roundToInt()
                                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                                val dy = (dragAmount.y * sensitivity).roundToInt()
                                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                                if (dx.toInt() != 0 || dy.toInt() != 0) {
                                    connProvider()?.sendMouseMove(dx, dy)
                                }
                            }
                        },
                )
            }

            // 2. Top-Left Sleek Collapsible Floating Orb
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 10.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .alpha(if (menuExpanded || showSettings) 0.95f else 0.45f)
                        .clip(CircleShape)
                        .lunarGlassSurface(cornerRadius = 17.dp, active = menuExpanded)
                        .clickable { menuExpanded = !menuExpanded },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (menuExpanded) Icons.Rounded.Close else Icons.Rounded.Tune,
                        contentDescription = "Remote Desktop Controls",
                        tint = palette.silverHighlight,
                        modifier = Modifier.size(18.dp),
                    )
                }

                AnimatedVisibility(visible = menuExpanded, enter = fadeIn(), exit = fadeOut()) {
                    Row(
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.large)
                            .lunarGlassSurface(cornerRadius = 18.dp, active = true)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = controlsVisible,
                            onClick = {
                                controlsVisible = !controlsVisible
                                menuExpanded = false
                            },
                            leadingIcon = { Icon(Icons.Rounded.Mouse, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(if (controlsVisible) "Pad ON" else "Pad OFF") },
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                menuExpanded = false
                                onToggleKeyboard()
                            },
                            leadingIcon = { Icon(Icons.Rounded.Keyboard, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("KB") },
                        )
                        FilterChip(
                            selected = showSettings,
                            onClick = {
                                showSettings = !showSettings
                                menuExpanded = false
                            },
                            leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Menu") },
                        )
                    }
                }
            }

            // 3. Dedicated Right-Edge Scroll Controls
            if (controlsVisible) {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = false,
                        onClick = { connProvider()?.sendMouseHighResScroll(240) },
                        label = { Text("▲") },
                    )
                    FilterChip(
                        selected = false,
                        onClick = { connProvider()?.sendMouseHighResScroll(-240) },
                        label = { Text("▼") },
                    )
                }
            }

            // 4. Compact Bottom Dock: Modifiers + Shortcuts + LMB / MMB / RMB
            if (controlsVisible) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .clip(MaterialTheme.shapes.large)
                            .lunarGlassSurface(cornerRadius = 16.dp)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = ctrlHeld,
                            onClick = {
                                ctrlHeld = !ctrlHeld
                                connProvider()?.sendKeyboardInput(
                                    (0x8000 or 0xA2).toShort(),
                                    if (ctrlHeld) KeyboardPacket.KEY_DOWN else KeyboardPacket.KEY_UP,
                                    currentMods(),
                                    0,
                                )
                            },
                            label = { Text("Ctrl") },
                        )
                        FilterChip(
                            selected = shiftHeld,
                            onClick = {
                                shiftHeld = !shiftHeld
                                connProvider()?.sendKeyboardInput(
                                    (0x8000 or 0xA0).toShort(),
                                    if (shiftHeld) KeyboardPacket.KEY_DOWN else KeyboardPacket.KEY_UP,
                                    currentMods(),
                                    0,
                                )
                            },
                            label = { Text("Shift") },
                        )
                        FilterChip(
                            selected = altHeld,
                            onClick = {
                                altHeld = !altHeld
                                connProvider()?.sendKeyboardInput(
                                    (0x8000 or 0xA4).toShort(),
                                    if (altHeld) KeyboardPacket.KEY_DOWN else KeyboardPacket.KEY_UP,
                                    currentMods(),
                                    0,
                                )
                            },
                            label = { Text("Alt") },
                        )
                        FilterChip(
                            selected = winHeld,
                            onClick = {
                                winHeld = !winHeld
                                connProvider()?.sendKeyboardInput(
                                    (0x8000 or 0x5B).toShort(),
                                    if (winHeld) KeyboardPacket.KEY_DOWN else KeyboardPacket.KEY_UP,
                                    currentMods(),
                                    0,
                                )
                            },
                            label = { Text("Win") },
                        )
                        FilterChip(selected = false, onClick = { sendShortcut(0x1B) }, label = { Text("Esc") })
                        FilterChip(selected = false, onClick = { sendShortcut(0xA4, 0x09) }, label = { Text("Alt+Tab") })
                        FilterChip(selected = false, onClick = { sendShortcut(0xA2, 0x43) }, label = { Text("Copy") })
                        FilterChip(selected = false, onClick = { sendShortcut(0xA2, 0x56) }, label = { Text("Paste") })
                        FilterChip(selected = false, onClick = onToggleKeyboard, label = { Text("KB") })
                    }

                    Row(
                        modifier = Modifier
                            .widthIn(max = 420.dp)
                            .fillMaxWidth()
                            .height(42.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "Left" to MouseButtonPacket.BUTTON_LEFT,
                            "Middle" to MouseButtonPacket.BUTTON_MIDDLE,
                            "Right" to MouseButtonPacket.BUTTON_RIGHT,
                        ).forEach { (label, btn) ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                                    .clip(MaterialTheme.shapes.medium)
                                    .lunarGlassSurface(cornerRadius = 12.dp)
                                    .pointerInput(btn) {
                                        awaitPointerEventScope {
                                            while (true) {
                                                val ev = awaitPointerEvent()
                                                for (c in ev.changes) {
                                                    if (c.pressed && !c.previousPressed) {
                                                        connProvider()?.sendMouseButtonDown(btn)
                                                        c.consume()
                                                    } else if (!c.pressed && c.previousPressed) {
                                                        connProvider()?.sendMouseButtonUp(btn)
                                                        c.consume()
                                                    }
                                                }
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(label, style = MaterialTheme.typography.labelMedium, color = palette.textPrimary)
                            }
                        }
                    }
                }
            }

            // 5. Remote Desktop Settings Modal
            if (showSettings) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(min = 300.dp, max = 420.dp)
                        .clip(MaterialTheme.shapes.large)
                        .lunarGlassSurface(active = true)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Remote Desktop Settings", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary, modifier = Modifier.weight(1f))
                        FilterChip(selected = false, onClick = { showSettings = false }, label = { Text("Close") })
                    }
                    Text("Pointer Sensitivity: ${(sensitivity * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Slider(value = sensitivity, onValueChange = { sensitivity = it }, valueRange = 0.5f..3.0f)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                releaseAllDesktopInputs()
                                showSettings = false
                            },
                            label = { Text("Unstick Keys") },
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                releaseAllDesktopInputs()
                                onDisconnect()
                            },
                            label = { Text("Exit Desktop") },
                        )
                    }
                }
            }
        }
    }
}
