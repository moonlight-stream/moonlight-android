package com.limelight.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.limelight.rust.BuiltinProfiles
import com.limelight.rust.ControllerMaterialPreset
import com.limelight.rust.OperatingMode
import com.limelight.ui.screens.ControllerOnlyScreen
import com.limelight.ui.screens.ControllerStudioScreen
import com.limelight.ui.screens.HomeScreen
import com.limelight.ui.screens.HostAppSummary
import com.limelight.ui.screens.HostLibraryScreen
import com.limelight.ui.screens.PairedHostSummary
import com.limelight.ui.screens.RemoteDesktopScreen
import com.limelight.ui.screens.SettingsScreen
import com.limelight.ui.screens.StreamingScreen
import com.limelight.ui.theme.LunarAccessibilityConfig
import com.limelight.ui.theme.LunarAppearance
import com.limelight.ui.theme.MoonlightLunarTheme

@Composable
fun MoonlightRootApp(
    hosts: List<PairedHostSummary>,
    apps: List<HostAppSummary>,
    activeHostName: String,
    onAddHostManually: () -> Unit,
    onSelectHost: (PairedHostSummary, onReadyForLibrary: () -> Unit) -> Unit,
    onLaunchApp: (HostAppSummary) -> Unit,
    onLaunchQuickStream: () -> Unit,
    onLandscapeModeChanged: (Boolean) -> Unit,
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: "home"

    LaunchedEffect(currentRoute) {
        val landscape = currentRoute in setOf("controller_only", "streaming", "remote_desktop", "studio")
        onLandscapeModeChanged(landscape)
    }

    var appearance by remember { mutableStateOf(LunarAppearance.Dark) }
    var accessibility by remember { mutableStateOf(LunarAccessibilityConfig()) }
    var selectedMode by remember { mutableStateOf(OperatingMode.GameStreaming) }
    var activeProfile by remember { mutableStateOf(BuiltinProfiles.xboxStandard()) }
    var materialPreset by remember { mutableStateOf(ControllerMaterialPreset.FrostedGlass) }
    var controllerOpacity by remember { mutableFloatStateOf(0.85f) }
    val displayHostName = hosts.firstOrNull()?.name ?: activeHostName

    MoonlightLunarTheme(appearance = appearance, accessibility = accessibility) {
        NavHost(navController = navController, startDestination = "home") {
            composable("home") {
                HomeScreen(
                    hosts = hosts,
                    recentApps = apps,
                    selectedMode = selectedMode,
                    onSelectMode = { selectedMode = it },
                    onAddHost = onAddHostManually,
                    onOpenHost = { host ->
                        onSelectHost(host) {
                            navController.navigate("library")
                        }
                    },
                    onLaunchApp = onLaunchApp,
                    onLaunchMode = { mode ->
                        when (mode) {
                            OperatingMode.GameStreaming -> onLaunchQuickStream()
                            OperatingMode.RemoteDesktop -> navController.navigate("remote_desktop")
                            OperatingMode.ControllerOnly -> navController.navigate("controller_only")
                        }
                    },
                    onOpenStudio = { navController.navigate("studio") },
                    onOpenSettings = { navController.navigate("settings") },
                )
            }
            composable("library") {
                HostLibraryScreen(
                    hostName = activeHostName,
                    apps = apps,
                    onLaunchApp = onLaunchApp,
                    onBack = { navController.popBackStack() },
                )
            }
            composable("streaming") {
                StreamingScreen(
                    hostName = displayHostName,
                    profile = activeProfile,
                    material = materialPreset,
                    opacity = controllerOpacity,
                    onTouchEvent = {},
                    onOpenStudio = { navController.navigate("studio") },
                    onExit = { navController.popBackStack() },
                )
            }
            composable("controller_only") {
                ControllerOnlyScreen(
                    hostName = displayHostName,
                    profile = activeProfile,
                    material = materialPreset,
                    opacity = controllerOpacity,
                    onTouchEvent = {},
                    onExit = { navController.popBackStack() },
                )
            }
            composable("remote_desktop") {
                RemoteDesktopScreen(
                    hostName = displayHostName,
                    onRelativeMove = { _, _ -> },
                    onMouseButton = { _, _ -> },
                    onScroll = {},
                    onInvokeKeyboard = {},
                    onExit = { navController.popBackStack() },
                )
            }
            composable("studio") {
                ControllerStudioScreen(
                    initialProfile = activeProfile,
                    initialMaterial = materialPreset,
                    initialOpacity = controllerOpacity,
                    onApplyProfile = { p, m, o ->
                        activeProfile = p
                        materialPreset = m
                        controllerOpacity = o
                    },
                    onBack = { navController.popBackStack() },
                )
            }
            composable("settings") {
                SettingsScreen(
                    appearance = appearance,
                    onAppearanceChange = { appearance = it },
                    accessibility = accessibility,
                    onAccessibilityChange = { accessibility = it },
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
