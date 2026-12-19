package com.limelight;

import androidx.xr.runtime.math.Pose;

/**
 * HeadLookController — "be inside the world": converts the XR head pose into a
 * virtual right-stick that turns the game camera with the head. VIVR-style
 * head-look (design reuse: thenayr/vivr, GPL-3.0) implemented client-side so it
 * works with the wearer's physical pad over the normal Moonlight input path.
 *
 * Rate control: the stick value is proportional to the angle between the head
 * direction and the reference direction (captured on enable). Turn your head
 * past the dead zone and the camera turns with you; inside the dead zone the
 * camera holds. Recenter re-captures the reference.
 */
public final class HeadLookController {
    public static volatile boolean enabled = false;
    public static volatile float deadzoneDeg = 4.0f;
    public static volatile float fullDeflectionDeg = 22.0f;
    public static volatile float pitchGainScale = 0.7f; // pitch feels faster than yaw

    private static volatile boolean referenceValid = false;
    private static volatile float refYaw, refPitch;

    private HeadLookController() {}

    /** Feed the current head pose (from the XR head-pose loop). */
    public static void feedHeadPose(Pose pose) {
        if (!enabled) return;
        float qx = pose.getRotation().getX(), qy = pose.getRotation().getY();
        float qz = pose.getRotation().getZ(), qw = pose.getRotation().getW();
        float yaw = (float) Math.atan2(2.0 * (qw * qy + qx * qz),
                1.0 - 2.0 * (qy * qy + qz * qz));
        float pitch = (float) Math.asin(Math.max(-1.0, Math.min(1.0,
                2.0 * (qw * qx - qy * qz))));
        if (!referenceValid) {
            refYaw = yaw;
            refPitch = pitch;
            referenceValid = true;
        }
        curYaw = yaw;
        curPitch = pitch;
    }

    private static volatile float curYaw, curPitch;

    /** Recapture the reference direction (camera holds where it is). */
    public static void recenter() {
        refYaw = curYaw;
        refPitch = curPitch;
        referenceValid = curYaw != 0 || curPitch != 0 || true;
    }

    public static void reset() {
        referenceValid = false;
    }

    /**
     * Compute the head-look right-stick override. Returns false when disabled
     * or before any head pose arrived (caller keeps the physical stick).
     */
    public static boolean computeStick(short[] out) {
        if (!enabled || !referenceValid) return false;
        float yawErr = (float) Math.IEEEremainder(curYaw - refYaw, 2.0 * Math.PI); // +left
        float pitchErr = curPitch - refPitch;                                       // +up
        float dead = (float) Math.toRadians(deadzoneDeg);
        float full = (float) Math.toRadians(fullDeflectionDeg);
        float sx = axisResponse(Math.abs(yawErr) < dead ? 0 : yawErr, dead, full);
        float sy = axisResponse(Math.abs(pitchErr) < dead ? 0 : pitchErr, dead, full) * pitchGainScale;
        // Game convention: stick X positive turns the camera right; head yaw is
        // positive-left, so a leftward error gives negative X.
        out[0] = toShort(-sx);
        out[1] = toShort(sy);
        return true;
    }

    private static float axisResponse(float err, float dead, float full) {
        float mag = Math.abs(err);
        float sign = Math.signum(err);
        if (mag <= dead) return 0;
        float t = Math.min(1.0f, (mag - dead) / (full - dead));
        return sign * t * t; // quadratic ease: gentle near center, strong when far
    }

    private static short toShort(float v) {
        return (short) Math.max(-0x7FFE, Math.min(0x7FFE, v * 0x7FFE));
    }
}
