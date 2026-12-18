package com.limelight.ui.controller

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.limelight.rust.BuiltinProfiles
import com.limelight.rust.ComponentKind
import com.limelight.rust.ComponentShape
import com.limelight.rust.ControllerMaterialPreset
import com.limelight.rust.VirtualComponentSpec
import com.limelight.ui.shaders.lunarGlassSurface
import com.limelight.ui.theme.LocalLunarPalette
import com.limelight.ui.theme.LunarAccessibilityConfig
import com.limelight.ui.theme.LunarAppearance
import com.limelight.ui.theme.MoonlightLunarTheme
import kotlin.math.abs

/**
 * In-stream overlay mounted inside `Game.java` on top of `streamView`.
 *
 * Provides:
 * - Toggle Virtual Controller ON/OFF (passes touches through to Sunshine desktop when OFF)
 * - Live switching between Xbox, Nintendo Switch, and Custom MMORPG/Keyboard controllers
 * - Software Keyboard toggle button (`KB`)
 * - In-stream Settings drawer (Material, Opacity, Left-Handed, Drag-to-Move Edit Mode, Add Custom Key)
 * - Direct, immediate GameStream input transmission via [LiveInputDispatcher]
 */
@Composable
fun LiveStreamControllerOverlay(
    dispatcher: LiveInputDispatcher,
    onToggleKeyboard: () -> Unit,
    onDisconnect: () -> Unit,
) {
    var controllerEnabled by remember { mutableStateOf(true) }
    var showSettingsPanel by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(false) }
    var profile by remember { mutableStateOf(BuiltinProfiles.xboxStandard()) }
    var material by remember { mutableStateOf(ControllerMaterialPreset.FrostedGlass) }
    var opacity by remember { mutableFloatStateOf(0.80f) }
    var leftHanded by remember { mutableStateOf(false) }
    var selectedEditId by remember { mutableStateOf<String?>(null) }
    var customKeySeq by remember { mutableIntStateOf(1) }

    DisposableEffect(Unit) {
        onDispose {
            dispatcher.releaseAll()
        }
    }

    MoonlightLunarTheme(
        appearance = LunarAppearance.Dark,
        accessibility = LunarAccessibilityConfig(leftHandedLayout = leftHanded),
    ) {
        val palette = LocalLunarPalette.current

        Box(modifier = Modifier.fillMaxSize()) {
            // 1. Virtual Controller Canvas (only mounted when enabled so OFF passes all touches to stream)
            if (controllerEnabled) {
                VirtualControllerCanvas(
                    profile = profile,
                    materialPreset = material,
                    opacity = opacity,
                    selectedComponentId = if (editMode) selectedEditId else null,
                    modifier = if (!editMode) Modifier else Modifier.pointerInput(profile) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                val ny = (offset.y / size.height).coerceIn(0f, 1f)
                                val hit = profile.components.lastOrNull { c ->
                                    val cx = if (leftHanded) 1f - c.x else c.x
                                    abs(nx - cx) <= c.width * 0.5f && abs(ny - c.y) <= c.height * 0.5f
                                }
                                selectedEditId = hit?.id
                            },
                            onDrag = { change, dragAmount ->
                                val id = selectedEditId ?: return@detectDragGestures
                                change.consume()
                                val dx = (if (leftHanded) -dragAmount.x else dragAmount.x) / size.width
                                val dy = dragAmount.y / size.height
                                profile = profile.copy(
                                    components = profile.components.map { c ->
                                        if (c.id == id) {
                                            c.copy(
                                                x = (c.x + dx).coerceIn(0.05f, 0.95f),
                                                y = (c.y + dy).coerceIn(0.08f, 0.92f),
                                            )
                                        } else c
                                    },
                                )
                            },
                        )
                    },
                    onTouchEvent = { ev ->
                        if (!editMode) {
                            dispatcher.handleTouch(profile, ev, leftHanded)
                        }
                    },
                )
            }

            // 2. Compact Floating Top Toolbar (Controller ON/OFF, Keyboard, Settings)
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
                    .clip(MaterialTheme.shapes.large)
                    .lunarGlassSurface(active = showSettingsPanel || editMode)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = controllerEnabled,
                    onClick = {
                        if (controllerEnabled) {
                            dispatcher.releaseAll()
                            editMode = false
                        }
                        controllerEnabled = !controllerEnabled
                    },
                    label = { Text(if (controllerEnabled) "Pad ON" else "Pad OFF") },
                )
                FilterChip(
                    selected = false,
                    onClick = onToggleKeyboard,
                    label = { Text("KB") },
                )
                FilterChip(
                    selected = showSettingsPanel,
                    onClick = { showSettingsPanel = !showSettingsPanel },
                    label = { Text("Settings") },
                )
                if (editMode) {
                    FilterChip(
                        selected = true,
                        onClick = { editMode = false },
                        label = { Text("Done Edit") },
                    )
                }
            }

            // 3. In-Stream Controller Settings & Customizer Drawer
            if (showSettingsPanel) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(min = 320.dp, max = 480.dp)
                        .clip(MaterialTheme.shapes.large)
                        .lunarGlassSurface(active = true)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Virtual Controller Settings",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        FilterChip(selected = false, onClick = { showSettingsPanel = false }, label = { Text("Close") })
                    }

                    Text("Layout Preset (Xbox / Nintendo / Custom)", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        BuiltinProfiles.allPresets().forEach { preset ->
                            FilterChip(
                                selected = profile.id == preset.id,
                                onClick = {
                                    dispatcher.releaseAll()
                                    profile = preset
                                    controllerEnabled = true
                                },
                                label = { Text(preset.name) },
                            )
                        }
                    }

                    Text("Add Custom Key Button to Overlay", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        listOf("Space", "E", "Q", "R", "F", "Tab", "Esc", "Shift", "LMB", "RMB").forEach { keyLabel ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    val newId = "custom_${keyLabel.lowercase()}_${customKeySeq++}"
                                    val newComp = VirtualComponentSpec(
                                        id = newId,
                                        kind = if (keyLabel == "LMB" || keyLabel == "RMB") ComponentKind.MouseButton else ComponentKind.MomentaryButton,
                                        label = keyLabel,
                                        x = 0.50f,
                                        y = 0.50f,
                                        width = 0.08f,
                                        height = 0.13f,
                                        shape = ComponentShape.RoundedRect,
                                        bindingSummary = keyLabel,
                                    )
                                    profile = profile.copy(components = profile.components + newComp)
                                    selectedEditId = newId
                                    controllerEnabled = true
                                    editMode = true
                                    showSettingsPanel = false
                                },
                                label = { Text("+$keyLabel") },
                            )
                        }
                    }

                    Text("Material Style", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        listOf(
                            ControllerMaterialPreset.FrostedGlass,
                            ControllerMaterialPreset.Graphite,
                            ControllerMaterialPreset.Oled,
                            ControllerMaterialPreset.Minimal,
                            ControllerMaterialPreset.Transparent,
                        ).forEach { m ->
                            FilterChip(
                                selected = material == m,
                                onClick = { material = m },
                                label = { Text(m.displayName) },
                            )
                        }
                    }

                    Text("Opacity: ${(opacity * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.2f..1.0f)

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Left-Handed Mirror", style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary, modifier = Modifier.weight(1f))
                        Switch(checked = leftHanded, onCheckedChange = { leftHanded = it })
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = editMode,
                            onClick = {
                                dispatcher.releaseAll()
                                controllerEnabled = true
                                editMode = !editMode
                                showSettingsPanel = false
                            },
                            label = { Text(if (editMode) "Stop Moving Buttons" else "Move Buttons") },
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                dispatcher.releaseAll()
                                showSettingsPanel = false
                            },
                            label = { Text("Unstick Keys") },
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                dispatcher.releaseAll()
                                onDisconnect()
                            },
                            label = { Text("Exit Stream") },
                        )
                    }
                }
            }
        }
    }
}
