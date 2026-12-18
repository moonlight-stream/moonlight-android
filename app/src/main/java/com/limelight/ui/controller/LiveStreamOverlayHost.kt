package com.limelight.ui.controller

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.limelight.nvstream.NvConnection

/**
 * Java-friendly bridge to mount either [LiveStreamControllerOverlay] (for GameStreaming & ControllerOnly)
 * or [LiveRemoteDesktopOverlay] (for RemoteDesktop) inside `Game.java`.
 */
object LiveStreamOverlayHost {
    const val EXTRA_OPERATING_MODE = "MoonlightRustOperatingMode"
    const val MODE_GAME_STREAMING = "game_streaming"
    const val MODE_REMOTE_DESKTOP = "remote_desktop"
    const val MODE_CONTROLLER_ONLY = "controller_only"

    @JvmStatic
    fun attach(
        activity: ComponentActivity,
        rootContainer: FrameLayout,
        operatingMode: String?,
        connSupplier: () -> NvConnection?,
        onToggleKeyboard: Runnable,
        onDisconnect: Runnable,
    ): LiveInputDispatcher {
        val dispatcher = LiveInputDispatcher(
            connProvider = connSupplier,
            onInvokeKeyboard = { onToggleKeyboard.run() },
        )
        val isRemoteDesktop = operatingMode == MODE_REMOTE_DESKTOP
        val composeView = ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                if (isRemoteDesktop) {
                    LiveRemoteDesktopOverlay(
                        connProvider = connSupplier,
                        onToggleKeyboard = { onToggleKeyboard.run() },
                        onDisconnect = { onDisconnect.run() },
                    )
                } else {
                    LiveStreamControllerOverlay(
                        dispatcher = dispatcher,
                        onToggleKeyboard = { onToggleKeyboard.run() },
                        onDisconnect = { onDisconnect.run() },
                    )
                }
            }
        }
        rootContainer.addView(
            composeView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        return dispatcher
    }
}
