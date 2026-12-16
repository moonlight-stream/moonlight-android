package com.limelight

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.xr.arcore.ArDevice
import androidx.xr.arcore.Hand
import androidx.xr.arcore.HandJointType
import androidx.xr.runtime.Session
import androidx.xr.runtime.math.Pose
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * AndroidXRXrSensors — sends the XR runtime's 6DoF head pose (ArDevice) and
 * hand joints (Hand.left/right) through AndroidXRSensors' UDP channel.
 *
 * Head pose: type 7, ~66 Hz, device elapsedRealtimeNanos; position + quaternion
 * in the session tracking space. Requires a Jetpack XR Session (full-space
 * activity today).
 * Hands: type 9, ~30 Hz per hand, all HandJointType joints with pose
 * (translation + quaternion); requires HAND_TRACKING permission, the
 * HAND_TRACKING_MODE metadata and session configured with HandTrackingMode.BOTH.
 */
object AndroidXRXrSensors {
    private var scope: CoroutineScope? = null
    @Volatile private var running = false

    @JvmStatic
    fun start(session: Session, headPose: Boolean, hands: Boolean): Boolean = start(session, headPose, hands, null)

    @JvmStatic
    fun start(session: Session, headPose: Boolean, hands: Boolean, context: Context?): Boolean {
        if (running) return true
        running = true
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        if (headPose) {
            s.launch {
                try {
                    val device = ArDevice.getInstance(session)
                    var lastError = 0L
                    while (isActive && running) {
                        try {
                            device.update()
                            val pose = device.state.value.devicePose
                            if (pose != null) {
                                val bb = ByteBuffer.allocate(8 + 12 + 16).order(ByteOrder.BIG_ENDIAN)
                                bb.putLong(SystemClock.elapsedRealtimeNanos())
                                putPose(bb, pose)
                                AndroidXRSensors.enqueuePacket(AndroidXRSensors.makePacket(AndroidXRSensors.TYPE_HEAD_POSE.toInt(), bb.array()))
                            }
                        } catch (e: Throwable) {
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastError > 2000) { lastError = now; AndroidXRSensors.xrError("head", e) }
                        }
                        delay(15)
                    }
                } catch (e: Throwable) {
                    AndroidXRSensors.xrError("head-loop", e)
                }
            }
        }
        if (hands) {
            s.launch {
                try {
                    if (context != null) {
                        while (isActive && running &&
                            context.checkSelfPermission("android.permission.HAND_TRACKING") != PackageManager.PERMISSION_GRANTED) {
                            delay(500)
                        }
                    }
                    if (!running) return@launch
                    val left = Hand.left(session)
                    val right = Hand.right(session)
                    AndroidXRSensors.xrLog("hands started left=${left != null} right=${right != null}")
                    var lastError = 0L
                    while (isActive && running) {
                        for ((idx, hand) in listOf(0 to left, 1 to right)) {
                            if (hand == null) continue
                            try {
                                hand.update()
                                val joints = hand.state.value.handJoints
                                if (joints.isNotEmpty()) {
                                    sendHand(idx, joints, SystemClock.elapsedRealtimeNanos())
                                }
                            } catch (e: Throwable) {
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastError > 2000) { lastError = now; AndroidXRSensors.xrError("hand$idx", e) }
                            }
                        }
                        delay(33)
                    }
                } catch (e: Throwable) {
                    AndroidXRSensors.xrError("hands-loop", e)
                }
            }
        }
        return true
    }

    private fun putPose(bb: ByteBuffer, pose: Pose) {
        val t = pose.translation
        val q = pose.rotation
        bb.putFloat(t.x); bb.putFloat(t.y); bb.putFloat(t.z)
        bb.putFloat(q.x); bb.putFloat(q.y); bb.putFloat(q.z); bb.putFloat(q.w)
    }

    private fun sendHand(handIdx: Int, joints: Map<HandJointType, Pose>, tNs: Long) {
        val bb = ByteBuffer.allocate(8 + 4 + joints.size * (1 + 12 + 16)).order(ByteOrder.BIG_ENDIAN)
        bb.putLong(tNs)
        bb.put(handIdx.toByte())
        bb.put((joints.size and 0xFF).toByte())
        bb.putShort(0)
        for ((type, pose) in joints) {
            bb.put((type.ordinal and 0xFF).toByte())
            putPose(bb, pose)
        }
        AndroidXRSensors.enqueuePacket(AndroidXRSensors.makePacket(AndroidXRSensors.TYPE_HAND.toInt(), bb.array()))
    }

    @JvmStatic
    fun stop() {
        running = false
        scope?.cancel()
        scope = null
    }
}
