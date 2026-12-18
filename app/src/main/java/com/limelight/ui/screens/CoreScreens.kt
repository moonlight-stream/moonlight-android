package com.limelight.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.limelight.rust.OperatingMode
import com.limelight.ui.shaders.lunarGlassSurface
import com.limelight.ui.theme.LocalLunarPalette
import com.limelight.ui.theme.LunarAccessibilityConfig
import com.limelight.ui.theme.LunarAppearance

data class PairedHostSummary(
    val id: String,
    val name: String,
    val address: String,
    val online: Boolean,
    val activeModeLabel: String,
)

data class HostAppSummary(
    val id: String,
    val title: String,
    val category: String,
)

@Composable
fun HomeScreen(
    hosts: List<PairedHostSummary>,
    recentApps: List<HostAppSummary>,
    selectedMode: OperatingMode,
    onSelectMode: (OperatingMode) -> Unit,
    onAddHost: () -> Unit,
    onOpenHost: (PairedHostSummary) -> Unit,
    onLaunchApp: (HostAppSummary) -> Unit,
    onLaunchMode: (OperatingMode) -> Unit,
    onOpenStudio: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = LocalLunarPalette.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Moonlight Rust", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                    Text("Precision streaming & programmable virtual input", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
                Row {
                    IconButton(onClick = onAddHost) {
                        Icon(Icons.Rounded.Add, contentDescription = "Add PC", tint = palette.silverHighlight)
                    }
                    IconButton(onClick = onOpenStudio) {
                        Icon(Icons.Rounded.Tune, contentDescription = "Controller Studio", tint = palette.silverHighlight)
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = palette.silverHighlight)
                    }
                }
            }
        }

        item {
            Text("Operating Mode", style = MaterialTheme.typography.titleMedium, color = palette.textSecondary)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OperatingMode.entries.forEach { mode ->
                    val active = mode == selectedMode
                    val icon = when (mode) {
                        OperatingMode.GameStreaming -> Icons.Rounded.PlayArrow
                        OperatingMode.RemoteDesktop -> Icons.Rounded.DesktopWindows
                        OperatingMode.ControllerOnly -> Icons.Rounded.Gamepad
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .lunarGlassSurface(active = active)
                            .clickable {
                                onSelectMode(mode)
                                onLaunchMode(mode)
                            }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(icon, contentDescription = mode.label, tint = if (active) palette.lunarAccent else palette.silverHighlight)
                        Text(mode.label, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text(mode.subtitle, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Paired & Discovered PCs", style = MaterialTheme.typography.titleMedium, color = palette.textSecondary)
                FilterChip(selected = false, onClick = onAddHost, label = { Text("+ Add IP") })
            }
            Spacer(Modifier.height(10.dp))
            if (hosts.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .lunarGlassSurface()
                        .clickable { onAddHost() }
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Searching LAN for Sunshine / Apollo...", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Text("Ensure Sunshine is running on the same Wi-Fi, or tap here to add your PC IP manually.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    hosts.forEach { host ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .lunarGlassSurface(active = host.online)
                                .clickable { onOpenHost(host) }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Computer, contentDescription = null, tint = palette.silverHighlight, modifier = Modifier.size(28.dp))
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(host.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                                Text("${host.address} · ${host.activeModeLabel}", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                            }
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(if (host.online) palette.statusConnected else palette.statusOffline),
                            )
                        }
                    }
                }
            }
        }

        if (recentApps.isNotEmpty()) {
            item {
                Text("Host Applications", style = MaterialTheme.typography.titleMedium, color = palette.textSecondary)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recentApps) { app ->
                        Column(
                            modifier = Modifier
                                .width(160.dp)
                                .clip(MaterialTheme.shapes.medium)
                                .lunarGlassSurface()
                                .clickable { onLaunchApp(app) }
                                .padding(14.dp),
                        ) {
                            Text(app.title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text(app.category, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HostLibraryScreen(
    hostName: String,
    apps: List<HostAppSummary>,
    onLaunchApp: (HostAppSummary) -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalLunarPalette.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(apps, query) {
        if (query.isBlank()) apps else apps.filter { it.title.contains(query, ignoreCase = true) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column {
                Text(hostName, style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                Text("Host Application Library", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
            FilterChip(selected = false, onClick = onBack, label = { Text("Back") })
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Filter games & desktop apps") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 170.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(filtered) { app ->
                Column(
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.medium)
                        .lunarGlassSurface()
                        .clickable { onLaunchApp(app) }
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(app.title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Text(app.category, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    appearance: LunarAppearance,
    onAppearanceChange: (LunarAppearance) -> Unit,
    accessibility: LunarAccessibilityConfig,
    onAccessibilityChange: (LunarAccessibilityConfig) -> Unit,
    onBack: () -> Unit,
) {
    val palette = LocalLunarPalette.current
    var search by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Settings", style = MaterialTheme.typography.headlineMedium, color = palette.textPrimary)
                FilterChip(selected = false, onClick = onBack, label = { Text("Done") })
            }
        }

        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Search settings") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if ("appearance theme oled dark light".contains(search.lowercase()) || search.isBlank()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .lunarGlassSurface()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Appearance", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LunarAppearance.entries.forEach { mode ->
                            FilterChip(
                                selected = mode == appearance,
                                onClick = { onAppearanceChange(mode) },
                                label = { Text(mode.label) },
                            )
                        }
                    }
                }
            }
        }

        if ("accessibility motion transparency shaders haptic left-handed".contains(search.lowercase()) || search.isBlank()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .lunarGlassSurface()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Rendering & Accessibility", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    SettingToggleRow("Reduced Motion", "Disable spring animations", accessibility.reducedMotion) {
                        onAccessibilityChange(accessibility.copy(reducedMotion = it))
                    }
                    SettingToggleRow("Reduced Transparency", "Opaque high-contrast surfaces", accessibility.reducedTransparency) {
                        onAccessibilityChange(accessibility.copy(reducedTransparency = it))
                    }
                    SettingToggleRow("Adaptive AGSL Shaders", "Procedural glass & lighting (API 33+)", accessibility.adaptiveShadersEnabled) {
                        onAccessibilityChange(accessibility.copy(adaptiveShadersEnabled = it))
                    }
                    SettingToggleRow("Left-Handed Controller Layout", "Mirror virtual controller horizontally", accessibility.leftHandedLayout) {
                        onAccessibilityChange(accessibility.copy(leftHandedLayout = it))
                    }
                    Text("Haptic Feedback Strength: ${(accessibility.hapticStrength * 100).toInt()}%", color = palette.textSecondary, style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = accessibility.hapticStrength,
                        onValueChange = { onAccessibilityChange(accessibility.copy(hapticStrength = it)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val palette = LocalLunarPalette.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = palette.textPrimary)
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = palette.textSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
