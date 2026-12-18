package com.limelight.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.limelight.rust.BuiltinProfiles
import com.limelight.rust.ControllerMaterialPreset
import com.limelight.rust.ControllerProfileSpec
import com.limelight.ui.controller.VirtualControllerCanvas
import com.limelight.ui.shaders.lunarGlassSurface
import com.limelight.ui.theme.LocalLunarPalette
import kotlin.math.abs
import kotlin.math.round

@Composable
fun ControllerStudioScreen(
    initialProfile: ControllerProfileSpec,
    initialMaterial: ControllerMaterialPreset,
    initialOpacity: Float,
    onApplyProfile: (ControllerProfileSpec, ControllerMaterialPreset, Float) -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalLunarPalette.current
    var profile by remember { mutableStateOf(initialProfile) }
    var material by remember { mutableStateOf(initialMaterial) }
    var opacity by remember { mutableFloatStateOf(initialOpacity) }
    var selectedId by remember { mutableStateOf<String?>(initialProfile.components.firstOrNull()?.id) }
    var gridSnap by remember { mutableStateOf(true) }
    var livePreview by remember { mutableStateOf(false) }

    val undoStack = remember { mutableStateListOf<ControllerProfileSpec>() }
    val redoStack = remember { mutableStateListOf<ControllerProfileSpec>() }

    val selectedComp = profile.components.find { it.id == selectedId }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(12.dp),
    ) {
        val isLandscape = maxWidth > maxHeight
        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(MaterialTheme.shapes.large)
                        .lunarGlassSurface(),
                ) {
                    if (gridSnap && !livePreview) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val stepX = size.width * 0.05f
                            val stepY = size.height * 0.05f
                            var x = stepX
                            while (x < size.width) {
                                drawLine(palette.hairline, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                                x += stepX
                            }
                            var y = stepY
                            while (y < size.height) {
                                drawLine(palette.hairline, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                                y += stepY
                            }
                        }
                    }

                    VirtualControllerCanvas(
                        profile = profile,
                        materialPreset = material,
                        opacity = opacity,
                        selectedComponentId = if (livePreview) null else selectedId,
                        modifier = if (livePreview) Modifier else Modifier.pointerInput(profile, gridSnap) {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                    val ny = (offset.y / size.height).coerceIn(0f, 1f)
                                    val hit = profile.components.lastOrNull { c ->
                                        abs(nx - c.x) <= c.width * 0.5f && abs(ny - c.y) <= c.height * 0.5f
                                    }
                                    if (hit != null) {
                                        selectedId = hit.id
                                        undoStack.add(profile)
                                        redoStack.clear()
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    val id = selectedId ?: return@detectDragGestures
                                    change.consume()
                                    val dx = dragAmount.x / size.width
                                    val dy = dragAmount.y / size.height
                                    profile = profile.copy(
                                        components = profile.components.map { c ->
                                            if (c.id == id) {
                                                val rawX = (c.x + dx).coerceIn(c.width * 0.5f, 1f - c.width * 0.5f)
                                                val rawY = (c.y + dy).coerceIn(c.height * 0.5f, 1f - c.height * 0.5f)
                                                val sx = if (gridSnap) round(rawX / 0.02f) * 0.02f else rawX
                                                val sy = if (gridSnap) round(rawY / 0.02f) * 0.02f else rawY
                                                c.copy(x = sx, y = sy)
                                            } else c
                                        },
                                    )
                                },
                            )
                        },
                    )

                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(selected = false, onClick = onBack, label = { Text("Back") })
                        FilterChip(selected = gridSnap, onClick = { gridSnap = !gridSnap }, label = { Text("Grid Snap") })
                        FilterChip(selected = livePreview, onClick = { livePreview = !livePreview }, label = { Text(if (livePreview) "Previewing" else "Edit Mode") })
                        FilterChip(
                            selected = false,
                            enabled = undoStack.isNotEmpty(),
                            onClick = {
                                if (undoStack.isNotEmpty()) {
                                    redoStack.add(profile)
                                    profile = undoStack.removeAt(undoStack.lastIndex)
                                }
                            },
                            label = { Text("Undo") },
                        )
                        FilterChip(
                            selected = false,
                            enabled = redoStack.isNotEmpty(),
                            onClick = {
                                if (redoStack.isNotEmpty()) {
                                    undoStack.add(profile)
                                    profile = redoStack.removeAt(redoStack.lastIndex)
                                }
                            },
                            label = { Text("Redo") },
                        )
                        FilterChip(
                            selected = true,
                            onClick = {
                                onApplyProfile(profile, material, opacity)
                                onBack()
                            },
                            label = { Text("Apply") },
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .width(260.dp)
                        .fillMaxHeight()
                        .clip(MaterialTheme.shapes.large)
                        .lunarGlassSurface()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Controller Studio", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                    Text("Preset", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        BuiltinProfiles.allPresets().forEach { preset ->
                            FilterChip(
                                selected = profile.id == preset.id,
                                onClick = {
                                    undoStack.add(profile)
                                    profile = preset
                                    selectedId = preset.components.firstOrNull()?.id
                                },
                                label = { Text(preset.name.substringBefore(" ")) },
                            )
                        }
                    }
                    Text("Material", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf(
                            ControllerMaterialPreset.FrostedGlass,
                            ControllerMaterialPreset.Graphite,
                            ControllerMaterialPreset.Oled,
                        ).forEach { m ->
                            FilterChip(
                                selected = material == m,
                                onClick = { material = m },
                                label = { Text(m.displayName.substringBefore(" ")) },
                            )
                        }
                    }
                    Text("Opacity: ${(opacity * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.2f..1.0f)
                    if (selectedComp != null) {
                        Text("Inspector: ${selectedComp.label}", style = MaterialTheme.typography.titleMedium, color = palette.lunarAccent)
                        Text("Binding: ${selectedComp.bindingSummary}", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        Text("Size: ${(selectedComp.width * 100).toInt()}% × ${(selectedComp.height * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.large)
                        .lunarGlassSurface(),
                ) {
                    VirtualControllerCanvas(
                        profile = profile,
                        materialPreset = material,
                        opacity = opacity,
                        selectedComponentId = if (livePreview) null else selectedId,
                    )
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .horizontalScroll(rememberScrollState())
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(selected = false, onClick = onBack, label = { Text("Back") })
                        FilterChip(selected = livePreview, onClick = { livePreview = !livePreview }, label = { Text(if (livePreview) "Preview" else "Edit") })
                        FilterChip(
                            selected = true,
                            onClick = {
                                onApplyProfile(profile, material, opacity)
                                onBack()
                            },
                            label = { Text("Apply") },
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(MaterialTheme.shapes.large)
                        .lunarGlassSurface()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        BuiltinProfiles.allPresets().forEach { preset ->
                            FilterChip(
                                selected = profile.id == preset.id,
                                onClick = {
                                    undoStack.add(profile)
                                    profile = preset
                                    selectedId = preset.components.firstOrNull()?.id
                                },
                                label = { Text(preset.name.substringBefore(" ")) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf(
                            ControllerMaterialPreset.FrostedGlass,
                            ControllerMaterialPreset.Graphite,
                            ControllerMaterialPreset.Oled,
                        ).forEach { m ->
                            FilterChip(
                                selected = material == m,
                                onClick = { material = m },
                                label = { Text(m.displayName.substringBefore(" ")) },
                            )
                        }
                    }
                    Text("Opacity: ${(opacity * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.2f..1.0f)
                }
            }
        }
    }
}
