package com.limelight.ui.theme

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring

/**
 * Coherent, physically inspired motion specs for Moonlight Rust.
 * All specs degrade cleanly to instant transitions when reduced-motion is enabled.
 */
object LunarMotion {
    fun <T> snappy(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)

    fun <T> tactile(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessHigh)

    fun <T> gentle(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessLow)
}
