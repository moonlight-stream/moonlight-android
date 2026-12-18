package com.limelight.rust

import org.json.JSONArray
import org.json.JSONObject

/**
 * Minimal JNI bridge to `libmoonlight_android_bridge.so`.
 *
 * Rust owns authoritative input state, profile validation, and editor history.
 * Compose/Canvas consumes presentation state and forwards raw touch events immediately.
 */
object RustBridge {
    @Volatile
    var isNativeLoaded: Boolean = false
        private set

    init {
        try {
            System.loadLibrary("moonlight_android_bridge")
            isNativeLoaded = true
        } catch (_: UnsatisfiedLinkError) {
            isNativeLoaded = false
        }
    }

    external fun nativeCreateController(profileJson: String, width: Float, height: Float): Long
    external fun nativeDestroyController(handle: Long)
    external fun nativePointerDown(handle: Long, pointerId: Int, x: Float, y: Float, refW: Short, refH: Short): String
    external fun nativePointerMove(handle: Long, pointerId: Int, x: Float, y: Float, refW: Short, refH: Short): String
    external fun nativePointerUp(handle: Long, pointerId: Int, x: Float, y: Float, refW: Short, refH: Short): String
    external fun nativeReleaseAll(handle: Long, refW: Short, refH: Short): String

    external fun nativePresetProfileJson(presetId: String): String
    external fun nativeCreateEditor(profileJson: String): Long
    external fun nativeDestroyEditor(handle: Long)
    external fun nativeEditorMove(handle: Long, componentId: String, x: Float, y: Float): String
    external fun nativeEditorUndo(handle: Long): String?
    external fun nativeEditorRedo(handle: Long): String?

    fun parseDispatchPackets(json: String): List<DispatchPacket> {
        if (json.isBlank() || json == "[]") return emptyList()
        val array = JSONArray(json)
        val result = ArrayList<DispatchPacket>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            when (obj.optString("kind")) {
                "keyboard" -> result.add(
                    DispatchPacket.Keyboard(
                        vkCode = obj.getInt("vk_code").toShort(),
                        action = obj.getInt("action").toByte(),
                        modifiers = obj.getInt("modifiers").toByte(),
                        flags = obj.getInt("flags").toByte(),
                    )
                )
                "mouse_move" -> result.add(
                    DispatchPacket.MouseMove(
                        dx = obj.getInt("dx").toShort(),
                        dy = obj.getInt("dy").toShort(),
                    )
                )
                "mouse_position" -> result.add(
                    DispatchPacket.MousePosition(
                        x = obj.getInt("x").toShort(),
                        y = obj.getInt("y").toShort(),
                        refWidth = obj.getInt("ref_width").toShort(),
                        refHeight = obj.getInt("ref_height").toShort(),
                    )
                )
                "mouse_button" -> result.add(
                    DispatchPacket.MouseButton(
                        action = obj.getInt("action").toByte(),
                        button = obj.getInt("button").toByte(),
                    )
                )
                "mouse_scroll_vertical" -> result.add(
                    DispatchPacket.MouseScrollVertical(amount = obj.getInt("amount").toShort())
                )
                "mouse_scroll_horizontal" -> result.add(
                    DispatchPacket.MouseScrollHorizontal(amount = obj.getInt("amount").toShort())
                )
                "multi_controller" -> result.add(
                    DispatchPacket.MultiController(
                        controllerNumber = obj.getInt("controller_number").toShort(),
                        activeGamepadMask = obj.getInt("active_gamepad_mask").toShort(),
                        buttonFlags = obj.getInt("button_flags"),
                        leftTrigger = obj.getInt("left_trigger").toByte(),
                        rightTrigger = obj.getInt("right_trigger").toByte(),
                        leftStickX = obj.getInt("left_stick_x").toShort(),
                        leftStickY = obj.getInt("left_stick_y").toShort(),
                        rightStickX = obj.getInt("right_stick_x").toShort(),
                        rightStickY = obj.getInt("right_stick_y").toShort(),
                    )
                )
                "layer_switch" -> result.add(
                    DispatchPacket.LayerSwitch(targetLayer = obj.getString("target_layer"))
                )
                "invoke_software_keyboard" -> result.add(DispatchPacket.InvokeSoftwareKeyboard)
            }
        }
        return result
    }
}

sealed interface DispatchPacket {
    data class Keyboard(val vkCode: Short, val action: Byte, val modifiers: Byte, val flags: Byte) : DispatchPacket
    data class MouseMove(val dx: Short, val dy: Short) : DispatchPacket
    data class MousePosition(val x: Short, val y: Short, val refWidth: Short, val refHeight: Short) : DispatchPacket
    data class MouseButton(val action: Byte, val button: Byte) : DispatchPacket
    data class MouseScrollVertical(val amount: Short) : DispatchPacket
    data class MouseScrollHorizontal(val amount: Short) : DispatchPacket
    data class MultiController(
        val controllerNumber: Short,
        val activeGamepadMask: Short,
        val buttonFlags: Int,
        val leftTrigger: Byte,
        val rightTrigger: Byte,
        val leftStickX: Short,
        val leftStickY: Short,
        val rightStickX: Short,
        val rightStickY: Short,
    ) : DispatchPacket
    data class LayerSwitch(val targetLayer: String) : DispatchPacket
    data object InvokeSoftwareKeyboard : DispatchPacket
}
