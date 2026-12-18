package com.limelight.ui.controller

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.limelight.nvstream.NvConnection

/**
 * Java-friendly bridge to mount [LiveStreamControllerOverlay] inside `Game.java`.
 */
object LiveStreamOverlayHost {
    @JvmStatic
    fun attach(
        activity: ComponentActivity,
        rootContainer: FrameLayout,
        connSupplier: () -> NvConnection?,
        onToggleKeyboard: Runnable,
        onDisconnect: Runnable,
    ): LiveInputDispatcher {
        val dispatcher = LiveInputDispatcher(
            connProvider = connSupplier,
            onInvokeKeyboard = { onToggleKeyboard.run() },
        )
        val composeView = ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                LiveStreamControllerOverlay(
                    dispatcher = dispatcher,
                    onToggleKeyboard = { onToggleKeyboard.run() },
                    onDisconnect = { onDisconnect.run() },
                )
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
