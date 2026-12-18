package com.limelight.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.limelight.rust.ControllerMaterialPreset
import com.limelight.rust.ControllerProfileSpec
import com.limelight.ui.controller.ControllerTouchEvent
import com.limelight.ui.controller.VirtualControllerCanvas
import com.limelight.ui.shaders.lunarGlassSurface
import com.limelight.ui.theme.LocalLunarPalette

@Composable
fun StreamingScreen(
    hostName: String,
    profile: ControllerProfileSpec,
    material: ControllerMaterialPreset,
    opacity: Float,
    onTouchEvent: (ControllerTouchEvent) -> Unit,
    onOpenStudio: () -> Unit,
    onExit: () -> Unit,
) {
    val palette = LocalLunarPalette.current
    var showOverlay by remember { mutableStateOf(true) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        // Video surface host container (MediaCodec SurfaceView binds here in active stream)
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Streaming Surface · $hostName", style = MaterialTheme.typography.titleMedium, color = palette.textSecondary)
        }

        if (showOverlay) {
            VirtualControllerCanvas(
                profile = profile,
                materialPreset = material,
                opacity = opacity,
                onTouchEvent = onTouchEvent,
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .safeDrawingPadding()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = showOverlay, onClick = { showOverlay = !showOverlay }, label = { Text("Controller") })
            FilterChip(selected = false, onClick = onOpenStudio, label = { Text("Studio") })
            FilterChip(selected = false, onClick = onExit, label = { Text("Disconnect") })
        }
    }
}

@Composable
fun ControllerOnlyScreen(
    hostName: String,
    profile: ControllerProfileSpec,
    material: ControllerMaterialPreset,
    opacity: Float,
    onTouchEvent: (ControllerTouchEvent) -> Unit,
    onExit: () -> Unit,
) {
    val palette = LocalLunarPalette.current

    var lastInputLabel by remember { mutableStateOf("Ready") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        VirtualControllerCanvas(
            profile = profile,
            materialPreset = material,
            opacity = opacity,
            onTouchEvent = { ev ->
                lastInputLabel = when (ev) {
                    is ControllerTouchEvent.Down -> "DOWN: ${ev.componentId}"
                    is ControllerTouchEvent.Move -> "MOVE: ${ev.componentId}"
                    is ControllerTouchEvent.Up -> "UP: ${ev.componentId}"
                }
                onTouchEvent(ev)
            },
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clip(MaterialTheme.shapes.large)
                .lunarGlassSurface(active = true)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(palette.statusConnected))
            Text(
                text = "Controller-Only · $lastInputLabel",
                style = MaterialTheme.typography.labelMedium,
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            FilterChip(selected = false, onClick = onExit, label = { Text("End") })
        }
    }
}

@Composable
fun RemoteDesktopScreen(
    hostName: String,
    onRelativeMove: (Float, Float) -> Unit,
    onMouseButton: (String, Boolean) -> Unit,
    onScroll: (Int) -> Unit,
    onInvokeKeyboard: () -> Unit,
    onExit: () -> Unit,
) {
    val palette = LocalLunarPalette.current
    var ctrlHeld by remember { mutableStateOf(false) }
    var shiftHeld by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .safeDrawingPadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Remote Desktop · $hostName", style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = ctrlHeld, onClick = { ctrlHeld = !ctrlHeld }, label = { Text("Ctrl") })
                FilterChip(selected = shiftHeld, onClick = { shiftHeld = !shiftHeld }, label = { Text("Shift") })
                FilterChip(selected = false, onClick = onInvokeKeyboard, label = { Text("Keyboard") })
                FilterChip(selected = false, onClick = onExit, label = { Text("Disconnect") })
            }
        }

        Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(MaterialTheme.shapes.large)
                    .lunarGlassSurface()
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            onRelativeMove(dragAmount.x, dragAmount.y)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("Precision Touchpad (Relative)", style = MaterialTheme.typography.titleMedium, color = palette.textSecondary)
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.align(Alignment.CenterVertically)) {
                FilterChip(selected = false, onClick = { onScroll(120) }, label = { Text("Scroll ▲") })
                FilterChip(selected = false, onClick = { onScroll(-120) }, label = { Text("Scroll ▼") })
            }
        }

        Row(modifier = Modifier.fillMaxWidth().height(56.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("Left Click" to "left", "Middle" to "middle", "Right Click" to "right").forEach { (label, id) ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(MaterialTheme.shapes.medium)
                        .lunarGlassSurface()
                        .pointerInput(id) {
                            awaitPointerEventScope {
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    for (c in ev.changes) {
                                        if (c.pressed && !c.previousPressed) {
                                            onMouseButton(id, true)
                                            c.consume()
                                        } else if (!c.pressed && c.previousPressed) {
                                            onMouseButton(id, false)
                                            c.consume()
                                        }
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                }
            }
        }
    }
}
