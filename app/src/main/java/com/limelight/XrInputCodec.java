package com.limelight;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * XrInputCodec — pure encoder for the AXR1 type-11 input payload.
 *
 * Layout (big-endian, after the 10-byte AXR1 header):
 *   t_ns u64, kind u8 (0 key, 1 motion, 2 controller pose), flags u8
 *   (bit0 = joystick source class), source u32, device_id i32, then the
 *   kind-specific body. See AndroidXRSensors for the per-kind fields.
 * No Android framework types are used here so the encoding can be checked
 * independently of a device.
 */
public final class XrInputCodec {
    public static final int KIND_KEY = 0;
    public static final int KIND_MOTION = 1;
    public static final int KIND_CONTROLLER_POSE = 2;
    public static final int HEADER_SIZE = 18;

    /** Controller pose validity bits; a bit marks the matching field group as present. */
    public static final int POSE_VALID = 1;
    public static final int POSE_ANGULAR_VELOCITY_VALID = 2;
    public static final int POSE_LINEAR_VELOCITY_VALID = 4;
    public static final int POSE_GRIP_VALID = 8;
    public static final int POSE_TRIGGER_VALID = 16;
    public static final int POSE_BUTTONS_VALID = 32;
    public static final int POSE_TOUCHPAD_VALID = 64;

    private XrInputCodec() {
    }

    private static void putHeader(ByteBuffer b, long timeNs, int kind, int flags, int source, int deviceId) {
        b.putLong(timeNs);
        b.put((byte) kind);
        b.put((byte) flags);
        b.putInt(source);
        b.putInt(deviceId);
    }

    /** Encode a key event payload (33 bytes). */
    public static byte[] keyPayload(long timeNs, int flags, int source, int deviceId,
                                    int action, int repeat, int keyCode, int metaState, int scanCode) {
        ByteBuffer b = ByteBuffer.allocate(HEADER_SIZE + 15).order(ByteOrder.BIG_ENDIAN);
        putHeader(b, timeNs, KIND_KEY, flags, source, deviceId);
        b.put((byte) (action & 0xFF));
        b.putShort((short) (repeat & 0xFFFF));
        b.putInt(keyCode);
        b.putInt(metaState);
        b.putInt(scanCode);
        return b.array();
    }

    /**
     * Encode a motion event payload. Pointer arrays must share a length and the
     * axes/axisValues arrays must share a length; only complete records are sent.
     */
    public static byte[] motionPayload(long timeNs, int flags, int source, int deviceId,
                                       int action, int metaState, int buttonState,
                                       int[] pointerIds, int[] toolTypes,
                                       float[] xs, float[] ys, float[] pressures,
                                       int[] axes, float[] axisValues) {
        int pointerCount = Math.min(pointerIds.length, Math.min(toolTypes.length,
                Math.min(xs.length, Math.min(ys.length, pressures.length))));
        int axisCount = Math.min(axes.length, axisValues.length);
        ByteBuffer b = ByteBuffer.allocate(HEADER_SIZE + 14 + pointerCount * 17 + axisCount * 6)
                .order(ByteOrder.BIG_ENDIAN);
        putHeader(b, timeNs, KIND_MOTION, flags, source, deviceId);
        b.putInt(action);
        b.putInt(metaState);
        b.putInt(buttonState);
        b.put((byte) (pointerCount & 0xFF));
        b.put((byte) (axisCount & 0xFF));
        for (int i = 0; i < pointerCount; i++) {
            b.putInt(pointerIds[i]);
            b.put((byte) (toolTypes[i] & 0xFF));
            b.putFloat(xs[i]);
            b.putFloat(ys[i]);
            b.putFloat(pressures[i]);
        }
        for (int i = 0; i < axisCount; i++) {
            b.putShort((short) (axes[i] & 0xFFFF));
            b.putFloat(axisValues[i]);
        }
        return b.array();
    }

    /** Encode a controller pose/state payload (93 bytes). */
    public static byte[] controllerPosePayload(long timeNs, int flags, int source, int deviceId,
                                               int controllerId, int validity,
                                               float px, float py, float pz,
                                               float qx, float qy, float qz, float qw,
                                               float avx, float avy, float avz,
                                               float lvx, float lvy, float lvz,
                                               float grip, float trigger, int buttons,
                                               float touchpadX, float touchpadY, boolean touchpadPressed) {
        ByteBuffer b = ByteBuffer.allocate(HEADER_SIZE + 75).order(ByteOrder.BIG_ENDIAN);
        putHeader(b, timeNs, KIND_CONTROLLER_POSE, flags, source, deviceId);
        b.put((byte) (controllerId & 0xFF));
        b.put((byte) (validity & 0xFF));
        b.putFloat(px);
        b.putFloat(py);
        b.putFloat(pz);
        b.putFloat(qx);
        b.putFloat(qy);
        b.putFloat(qz);
        b.putFloat(qw);
        b.putFloat(avx);
        b.putFloat(avy);
        b.putFloat(avz);
        b.putFloat(lvx);
        b.putFloat(lvy);
        b.putFloat(lvz);
        b.putFloat(grip);
        b.putFloat(trigger);
        b.putInt(buttons);
        b.putFloat(touchpadX);
        b.putFloat(touchpadY);
        b.put((byte) (touchpadPressed ? 1 : 0));
        return b.array();
    }
}
