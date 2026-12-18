package com.limelight.ui.controller

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.limelight.rust.BuiltinProfiles
import com.limelight.rust.ComponentKind
import com.limelight.rust.ComponentShape
import com.limelight.rust.ControllerMaterialPreset
import com.limelight.rust.ControllerProfileSpec
import com.limelight.rust.VirtualComponentSpec
import com.limelight.ui.shaders.lunarGlassSurface
import com.limelight.ui.theme.LocalLunarPalette
import com.limelight.ui.theme.LunarAccessibilityConfig
import com.limelight.ui.theme.LunarAppearance
import com.limelight.ui.theme.MoonlightLunarTheme
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

private const val PREFS_NAME = "moonlight_rust_controller_layouts"

private fun saveCustomProfile(context: Context, profile: ControllerProfileSpec) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val arr = JSONArray()
    for (c in profile.components) {
        arr.put(
            JSONObject().apply {
                put("id", c.id)
                put("kind", c.kind.name)
                put("label", c.label)
                put("x", c.x.toDouble())
                put("y", c.y.toDouble())
                put("width", c.width.toDouble())
                put("height", c.height.toDouble())
                put("shape", c.shape.name)
                put("bindingSummary", c.bindingSummary)
                put("isToggle", c.isToggle)
            }
        )
    }
    prefs.edit().putString("layout_${profile.id}", arr.toString()).apply()
}

private fun loadCustomProfile(context: Context, base: ControllerProfileSpec): ControllerProfileSpec {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val raw = prefs.getString("layout_${base.id}", null) ?: return base
    return try {
        val arr = JSONArray(raw)
        val comps = ArrayList<VirtualComponentSpec>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            comps.add(
                VirtualComponentSpec(
                    id = o.getString("id"),
                    kind = ComponentKind.valueOf(o.getString("kind")),
                    label = o.getString("label"),
                    x = o.getDouble("x").toFloat(),
                    y = o.getDouble("y").toFloat(),
                    width = o.getDouble("width").toFloat(),
                    height = o.getDouble("height").toFloat(),
                    shape = ComponentShape.valueOf(o.getString("shape")),
                    bindingSummary = o.optString("bindingSummary", ""),
                    isToggle = o.optBoolean("isToggle", false),
                )
            )
        }
        if (comps.isNotEmpty()) base.copy(components = comps) else base
    } catch (_: Exception) {
        base
    }
}

private fun clearCustomProfile(context: Context, profileId: String) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .remove("layout_$profileId")
        .apply()
}

/**
 * In-stream overlay mounted inside `Game.java` on top of `streamView`.
 *
 * Features a sleek, minimal top-left floating orb that expands on tap so gameplay
 * is unobstructed, plus full drag-and-drop + resize + persistent custom layouts.
 */
@Composable
fun LiveStreamControllerOverlay(
    dispatcher: LiveInputDispatcher,
    onToggleKeyboard: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val context = LocalContext.current

    var controllerEnabled by remember { mutableStateOf(true) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showSettingsPanel by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(false) }

    var profile by remember {
        mutableStateOf(loadCustomProfile(context, BuiltinProfiles.xboxStandard()))
    }
    var material by remember { mutableStateOf(ControllerMaterialPreset.FrostedGlass) }
    var opacity by remember { mutableFloatStateOf(0.78f) }
    var leftHanded by remember { mutableStateOf(false) }
    var selectedEditId by remember { mutableStateOf<String?>(null) }
    var customKeySeq by remember { mutableIntStateOf(1) }

    val selectedComp = profile.components.find { it.id == selectedEditId }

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
            // 1. Virtual Controller Canvas (when OFF, touches pass straight through to stream)
            val latestProfile by rememberUpdatedState(profile)
            if (controllerEnabled) {
                VirtualControllerCanvas(
                    profile = profile,
                    materialPreset = material,
                    opacity = opacity,
                    selectedComponentId = if (editMode) selectedEditId else null,
                    interactive = !editMode,
                    modifier = if (!editMode) Modifier else Modifier.pointerInput(editMode, leftHanded) {
                        var draggingId: String? = null
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                val change = event.changes.firstOrNull() ?: continue
                                val nx = (change.position.x / w).coerceIn(0f, 1f)
                                val ny = (change.position.y / h).coerceIn(0f, 1f)

                                if (change.pressed && !change.previousPressed) {
                                    val hit = hitTestComponent(latestProfile.components, nx, ny, w, h, leftHanded)
                                    draggingId = hit?.id
                                    selectedEditId = hit?.id
                                    if (hit != null) change.consume()
                                } else if (change.pressed && change.previousPressed) {
                                    val id = draggingId
                                    if (id != null) {
                                        val dx = (change.position.x - change.previousPosition.x) / w
                                        val dy = (change.position.y - change.previousPosition.y) / h
                                        val adjDx = if (leftHanded) -dx else dx
                                        profile = latestProfile.copy(
                                            components = latestProfile.components.map { c ->
                                                if (c.id == id) {
                                                    c.copy(
                                                        x = (c.x + adjDx).coerceIn(0.04f, 0.96f),
                                                        y = (c.y + dy).coerceIn(0.06f, 0.94f),
                                                    )
                                                } else c
                                            },
                                        )
                                        change.consume()
                                    }
                                } else if (!change.pressed && change.previousPressed) {
                                    if (draggingId != null) {
                                        saveCustomProfile(context, latestProfile)
                                        draggingId = null
                                        change.consume()
                                    }
                                }
                            }
                        }
                    },
                    onTouchEvent = { ev ->
                        if (!editMode) {
                            dispatcher.handleTouch(profile, ev, leftHanded)
                        }
                    },
                )
            }

            // 2. Sleek Unobtrusive Top-Left Floating Orb + Expandable Pill
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 10.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Tiny translucent orb (subtle 0.45 alpha when collapsed so it never distracts)
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .alpha(if (menuExpanded || showSettingsPanel || editMode) 0.95f else 0.45f)
                        .clip(CircleShape)
                        .lunarGlassSurface(cornerRadius = 17.dp, active = menuExpanded || editMode)
                        .clickable { menuExpanded = !menuExpanded },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (menuExpanded) Icons.Rounded.Close else Icons.Rounded.Tune,
                        contentDescription = "Stream Controls",
                        tint = palette.silverHighlight,
                        modifier = Modifier.size(18.dp),
                    )
                }

                AnimatedVisibility(
                    visible = menuExpanded,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.large)
                            .lunarGlassSurface(cornerRadius = 18.dp, active = true)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                                menuExpanded = false
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.Gamepad, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text(if (controllerEnabled) "ON" else "OFF") },
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                menuExpanded = false
                                onToggleKeyboard()
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.Keyboard, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text("KB") },
                        )
                        FilterChip(
                            selected = editMode,
                            onClick = {
                                dispatcher.releaseAll()
                                controllerEnabled = true
                                editMode = !editMode
                                menuExpanded = false
                                if (!editMode) {
                                    saveCustomProfile(context, profile)
                                }
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text("Layout") },
                        )
                        FilterChip(
                            selected = showSettingsPanel,
                            onClick = {
                                showSettingsPanel = !showSettingsPanel
                                menuExpanded = false
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text("Menu") },
                        )
                    }
                }
            }

            // 3. Compact Layout-Editing Bar (drag, resize selected or all buttons, delete, reset, save)
            if (editMode) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .horizontalScroll(rememberScrollState())
                        .clip(MaterialTheme.shapes.large)
                        .lunarGlassSurface(cornerRadius = 18.dp, active = true)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (selectedComp != null) "${selectedComp.label}" else "All Controls",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.lunarAccent,
                    )
                    FilterChip(
                        selected = false,
                        onClick = {
                            val targetId = selectedComp?.id
                            profile = profile.copy(
                                components = profile.components.map { c ->
                                    if (targetId == null || c.id == targetId) {
                                        c.copy(
                                            width = (c.width * 0.88f).coerceAtLeast(0.045f),
                                            height = (c.height * 0.88f).coerceAtLeast(0.06f),
                                        )
                                    } else c
                                },
                            )
                            saveCustomProfile(context, profile)
                        },
                        label = { Text(if (selectedComp != null) "Size −" else "All −") },
                    )
                    FilterChip(
                        selected = false,
                        onClick = {
                            val targetId = selectedComp?.id
                            profile = profile.copy(
                                components = profile.components.map { c ->
                                    if (targetId == null || c.id == targetId) {
                                        c.copy(
                                            width = (c.width * 1.14f).coerceAtMost(0.36f),
                                            height = (c.height * 1.14f).coerceAtMost(0.56f),
                                        )
                                    } else c
                                },
                            )
                            saveCustomProfile(context, profile)
                        },
                        label = { Text(if (selectedComp != null) "Size +" else "All +") },
                    )
                    if (selectedComp != null && selectedComp.id.startsWith("custom_")) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                profile = profile.copy(
                                    components = profile.components.filterNot { it.id == selectedComp.id },
                                )
                                saveCustomProfile(context, profile)
                                selectedEditId = null
                            },
                            leadingIcon = {
                                Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text("Del") },
                        )
                    }
                    FilterChip(
                        selected = false,
                        onClick = {
                            clearCustomProfile(context, profile.id)
                            val base = BuiltinProfiles.allPresets().find { it.id == profile.id }
                                ?: BuiltinProfiles.xboxStandard()
                            profile = base
                            selectedEditId = null
                        },
                        label = { Text("Reset") },
                    )
                    FilterChip(
                        selected = true,
                        onClick = {
                            saveCustomProfile(context, profile)
                            editMode = false
                            selectedEditId = null
                        },
                        label = { Text("Save") },
                    )
                }
            }

            // 4. In-Stream Controller Settings & Customizer Drawer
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
                                    profile = loadCustomProfile(context, preset)
                                    controllerEnabled = true
                                },
                                label = { Text(preset.name) },
                            )
                        }
                    }

                    Text("Add Custom Key Button", style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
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
                                editMode = true
                                showSettingsPanel = false
                            },
                            label = { Text("Customize Layout") },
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
