package com.limelight.ui.controller

import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.input.KeyboardPacket
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.rust.ComponentKind
import com.limelight.rust.ControllerProfileSpec
import com.limelight.rust.VirtualComponentSpec
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Live input dispatcher that translates [ControllerTouchEvent]s directly into
 * Moonlight [NvConnection] GameStream packets (Gamepad, Keyboard, Mouse, Scroll)
 * with reference-counted keys and deterministic [releaseAll] safety.
 */
class LiveInputDispatcher(
    private val connProvider: () -> NvConnection?,
    private val onInvokeKeyboard: () -> Unit,
) {
    private val heldKeysBySource = mutableMapOf<String, MutableSet<Int>>()
    private val keyRefCounts = mutableMapOf<Int, Int>()
    private val heldMouseBySource = mutableMapOf<String, MutableSet<Byte>>()
    private val mouseRefCounts = mutableMapOf<Byte, Int>()
    private val toggledSources = mutableSetOf<String>()

    private var buttonFlags: Int = 0
    private var leftTrigger: Byte = 0
    private var rightTrigger: Byte = 0
    private var leftStickX: Short = 0
    private var leftStickY: Short = 0
    private var rightStickX: Short = 0
    private var rightStickY: Short = 0

    fun handleTouch(
        profile: ControllerProfileSpec,
        event: ControllerTouchEvent,
        leftHanded: Boolean = false,
    ) {
        val comp = profile.components.find { it.id == event.componentId } ?: return
        when (event) {
            is ControllerTouchEvent.Down -> onDown(comp, event.normX, event.normY, leftHanded)
            is ControllerTouchEvent.Move -> onMove(comp, event.normX, event.normY, event.deltaX, event.deltaY, leftHanded)
            is ControllerTouchEvent.Up -> onUp(comp)
        }
    }

    private fun onDown(comp: VirtualComponentSpec, normX: Float, normY: Float, leftHanded: Boolean) {
        when (comp.kind) {
            ComponentKind.KeyboardLauncher -> {
                onInvokeKeyboard()
                return
            }
            ComponentKind.AnalogJoystick -> {
                val (nx, ny) = stickAxes(comp, normX, normY, leftHanded)
                updateStick(comp.id, nx, ny)
                return
            }
            ComponentKind.KeyboardJoystick -> {
                val (nx, ny) = stickAxes(comp, normX, normY, leftHanded)
                updateWasd(comp.id, nx, ny)
                return
            }
            ComponentKind.Touchpad -> return
            ComponentKind.ScrollButton -> {
                val delta: Short = if (comp.id.contains("up")) 120 else -120
                connProvider()?.sendMouseHighResScroll(delta)
                return
            }
            else -> {}
        }

        if (comp.isToggle) {
            if (comp.id in toggledSources) {
                toggledSources.remove(comp.id)
                releaseDigital(comp)
            } else {
                toggledSources.add(comp.id)
                pressDigital(comp)
            }
        } else {
            pressDigital(comp)
        }
    }

    private fun onMove(
        comp: VirtualComponentSpec,
        normX: Float,
        normY: Float,
        deltaX: Float,
        deltaY: Float,
        leftHanded: Boolean,
    ) {
        when (comp.kind) {
            ComponentKind.AnalogJoystick -> {
                val (nx, ny) = stickAxes(comp, normX, normY, leftHanded)
                updateStick(comp.id, nx, ny)
            }
            ComponentKind.KeyboardJoystick -> {
                val (nx, ny) = stickAxes(comp, normX, normY, leftHanded)
                updateWasd(comp.id, nx, ny)
            }
            ComponentKind.Touchpad -> {
                val dx = (deltaX * 1.2f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                val dy = (deltaY * 1.2f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                if (dx.toInt() != 0 || dy.toInt() != 0) {
                    connProvider()?.sendMouseMove(dx, dy)
                }
            }
            else -> {}
        }
    }

    private fun onUp(comp: VirtualComponentSpec) {
        when (comp.kind) {
            ComponentKind.AnalogJoystick -> {
                updateStick(comp.id, 0f, 0f)
                return
            }
            ComponentKind.KeyboardJoystick -> {
                syncSourceKeys(comp.id, emptySet())
                return
            }
            ComponentKind.Touchpad, ComponentKind.KeyboardLauncher, ComponentKind.ScrollButton -> return
            else -> {}
        }

        if (!comp.isToggle) {
            releaseDigital(comp)
        }
    }

    private fun pressDigital(comp: VirtualComponentSpec) {
        // 1. Gamepad triggers
        if (comp.id == "lt") {
            leftTrigger = 0xFF.toByte()
            sendGamepad()
            return
        }
        if (comp.id == "rt") {
            rightTrigger = 0xFF.toByte()
            sendGamepad()
            return
        }

        // 2. Gamepad buttons
        gamepadFlagFor(comp.id)?.let { flag ->
            buttonFlags = buttonFlags or flag
            sendGamepad()
            return
        }

        // 3. Mouse buttons
        mouseButtonFor(comp)?.let { btn ->
            acquireMouse(comp.id, btn)
            return
        }

        // 4. Keyboard / Combination bindings
        val vks = keyboardVksFor(comp)
        if (vks.isNotEmpty()) {
            for (vk in vks) {
                acquireKey(comp.id, vk)
            }
        }
    }

    private fun releaseDigital(comp: VirtualComponentSpec) {
        if (comp.id == "lt") {
            leftTrigger = 0
            sendGamepad()
            return
        }
        if (comp.id == "rt") {
            rightTrigger = 0
            sendGamepad()
            return
        }

        gamepadFlagFor(comp.id)?.let { flag ->
            buttonFlags = buttonFlags and flag.inv()
            sendGamepad()
            return
        }

        mouseButtonFor(comp)?.let { btn ->
            releaseMouse(comp.id, btn)
            return
        }

        syncSourceKeys(comp.id, emptySet())
    }

    fun releaseAll() {
        val conn = connProvider()
        // Release all held keyboard keys
        val allKeys = keyRefCounts.keys.toList()
        keyRefCounts.clear()
        heldKeysBySource.clear()
        for (vk in allKeys) {
            conn?.sendKeyboardInput((0x8000 or vk).toShort(), KeyboardPacket.KEY_UP, 0, 0)
        }

        // Release all held mouse buttons
        val allMouse = mouseRefCounts.keys.toList()
        mouseRefCounts.clear()
        heldMouseBySource.clear()
        for (btn in allMouse) {
            conn?.sendMouseButtonUp(btn)
        }

        toggledSources.clear()

        if (buttonFlags != 0 || leftTrigger.toInt() != 0 || rightTrigger.toInt() != 0 ||
            leftStickX.toInt() != 0 || leftStickY.toInt() != 0 ||
            rightStickX.toInt() != 0 || rightStickY.toInt() != 0
        ) {
            buttonFlags = 0
            leftTrigger = 0
            rightTrigger = 0
            leftStickX = 0
            leftStickY = 0
            rightStickX = 0
            rightStickY = 0
            sendGamepad()
        }
    }

    private fun updateStick(id: String, nx: Float, ny: Float) {
        val sx = (nx.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
        // GameStream +Y is UP; screen +Y is DOWN, so invert Y
        val sy = ((-ny).coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
        if (id == "left_stick") {
            leftStickX = sx
            leftStickY = sy
        } else {
            rightStickX = sx
            rightStickY = sy
        }
        sendGamepad()
    }

    private fun updateWasd(sourceId: String, nx: Float, ny: Float) {
        val desired = mutableSetOf<Int>()
        val threshold = 0.28f
        if (ny < -threshold) desired.add(0x57) // W (up)
        if (ny > threshold) desired.add(0x53)  // S (down)
        if (nx < -threshold) desired.add(0x41) // A (left)
        if (nx > threshold) desired.add(0x44)  // D (right)
        syncSourceKeys(sourceId, desired)
    }

    private fun sendGamepad() {
        connProvider()?.sendControllerInput(
            0.toShort(),
            1.toShort(),
            buttonFlags,
            leftTrigger,
            rightTrigger,
            leftStickX,
            leftStickY,
            rightStickX,
            rightStickY,
        )
    }

    private fun acquireKey(sourceId: String, vk: Int) {
        val set = heldKeysBySource.getOrPut(sourceId) { mutableSetOf() }
        if (set.add(vk)) {
            val count = (keyRefCounts[vk] ?: 0) + 1
            keyRefCounts[vk] = count
            if (count == 1) {
                connProvider()?.sendKeyboardInput((0x8000 or vk).toShort(), KeyboardPacket.KEY_DOWN, currentModifiers(), 0)
            }
        }
    }

    private fun releaseKey(vk: Int) {
        val cur = keyRefCounts[vk] ?: return
        val next = (cur - 1).coerceAtLeast(0)
        if (next == 0) {
            keyRefCounts.remove(vk)
            connProvider()?.sendKeyboardInput((0x8000 or vk).toShort(), KeyboardPacket.KEY_UP, currentModifiers(), 0)
        } else {
            keyRefCounts[vk] = next
        }
    }

    private fun syncSourceKeys(sourceId: String, desired: Set<Int>) {
        val current = heldKeysBySource[sourceId]?.toSet() ?: emptySet()
        for (old in current - desired) {
            heldKeysBySource[sourceId]?.remove(old)
            releaseKey(old)
        }
        for (added in desired - current) {
            acquireKey(sourceId, added)
        }
    }

    private fun acquireMouse(sourceId: String, button: Byte) {
        val set = heldMouseBySource.getOrPut(sourceId) { mutableSetOf() }
        if (set.add(button)) {
            val count = (mouseRefCounts[button] ?: 0) + 1
            mouseRefCounts[button] = count
            if (count == 1) {
                connProvider()?.sendMouseButtonDown(button)
            }
        }
    }

    private fun releaseMouse(sourceId: String, button: Byte) {
        val set = heldMouseBySource[sourceId] ?: return
        if (set.remove(button)) {
            val cur = mouseRefCounts[button] ?: return
            val next = (cur - 1).coerceAtLeast(0)
            if (next == 0) {
                mouseRefCounts.remove(button)
                connProvider()?.sendMouseButtonUp(button)
            } else {
                mouseRefCounts[button] = next
            }
        }
    }

    private fun currentModifiers(): Byte {
        var mods = 0
        if ((keyRefCounts[0xA0] ?: 0) > 0) mods = mods or KeyboardPacket.MODIFIER_SHIFT.toInt()
        if ((keyRefCounts[0xA2] ?: 0) > 0) mods = mods or KeyboardPacket.MODIFIER_CTRL.toInt()
        if ((keyRefCounts[0xA4] ?: 0) > 0) mods = mods or KeyboardPacket.MODIFIER_ALT.toInt()
        return mods.toByte()
    }

    private fun stickAxes(comp: VirtualComponentSpec, normX: Float, normY: Float, leftHanded: Boolean): Pair<Float, Float> {
        val cx = if (leftHanded) 1f - comp.x else comp.x
        val rx = (comp.width * 0.5f).coerceAtLeast(0.01f)
        val ry = (comp.height * 0.5f).coerceAtLeast(0.01f)
        var dx = (normX - cx) / rx
        var dy = (normY - comp.y) / ry
        val mag = hypot(dx, dy)
        if (mag > 1f) {
            dx /= mag
            dy /= mag
        }
        if (mag < 0.10f) return 0f to 0f
        return dx to dy
    }

    private fun gamepadFlagFor(id: String): Int? = when (id) {
        "btn_a" -> ControllerPacket.A_FLAG
        "btn_b" -> ControllerPacket.B_FLAG
        "btn_x" -> ControllerPacket.X_FLAG
        "btn_y" -> ControllerPacket.Y_FLAG
        "lb" -> ControllerPacket.LB_FLAG
        "rb" -> ControllerPacket.RB_FLAG
        "view" -> ControllerPacket.BACK_FLAG
        "menu" -> ControllerPacket.PLAY_FLAG
        "dpad_up" -> ControllerPacket.UP_FLAG
        "dpad_down" -> ControllerPacket.DOWN_FLAG
        "dpad_left" -> ControllerPacket.LEFT_FLAG
        "dpad_right" -> ControllerPacket.RIGHT_FLAG
        "ls_click" -> ControllerPacket.LS_CLK_FLAG
        "rs_click" -> ControllerPacket.RS_CLK_FLAG
        else -> null
    }

    private fun mouseButtonFor(comp: VirtualComponentSpec): Byte? = when {
        comp.id == "lmb" || comp.label.equals("LMB", ignoreCase = true) -> MouseButtonPacket.BUTTON_LEFT
        comp.id == "rmb" || comp.id == "cam_hold" || comp.label.equals("RMB", ignoreCase = true) -> MouseButtonPacket.BUTTON_RIGHT
        comp.id == "mmb" || comp.label.equals("MMB", ignoreCase = true) -> MouseButtonPacket.BUTTON_MIDDLE
        else -> null
    }

    private fun keyboardVksFor(comp: VirtualComponentSpec): List<Int> = when (comp.id) {
        "sprint" -> listOf(0xA0) // Left Shift
        "attack" -> listOf(0x46) // F
        "skill_1" -> listOf(0x31) // 1
        "combo_ctrl1" -> listOf(0xA2, 0x31) // Ctrl + 1
        "inventory" -> listOf(0x49) // I
        "map" -> listOf(0x4D) // M
        else -> when (comp.label.uppercase()) {
            "SPACE" -> listOf(0x20)
            "ESC" -> listOf(0x1B)
            "TAB" -> listOf(0x09)
            "SHIFT" -> listOf(0xA0)
            "CTRL" -> listOf(0xA2)
            "ENTER" -> listOf(0x0D)
            "E" -> listOf(0x45)
            "Q" -> listOf(0x51)
            "R" -> listOf(0x52)
            "F" -> listOf(0x46)
            "1" -> listOf(0x31)
            "2" -> listOf(0x32)
            "3" -> listOf(0x33)
            "4" -> listOf(0x34)
            else -> {
                val ch = comp.label.uppercase().singleOrNull()
                if (ch != null && ch in 'A'..'Z') listOf(ch.code)
                else if (ch != null && ch in '0'..'9') listOf(ch.code)
                else emptyList()
            }
        }
    }
}
