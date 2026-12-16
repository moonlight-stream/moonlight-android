package com.limelight

import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.xr.arcore.ArDevice
import androidx.xr.arcore.DepthMap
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
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater

/**
 * AndroidXRXrSensors — sends the XR runtime's 6DoF head pose (ArDevice), hand
 * joints (Hand.left/right) and depth map (DepthMap.mono/left/right) through
 * AndroidXRSensors' UDP channel.
 *
 * Head pose: type 7, ~66 Hz, device elapsedRealtimeNanos; position + quaternion
 * in the session tracking space. Requires a Jetpack XR Session with
 * DeviceTrackingMode.LAST_KNOWN.
 * Hands: type 9, ~30 Hz per hand, all HandJointType joints with pose
 * (translation + quaternion); requires HAND_TRACKING permission, the
 * HAND_TRACKING_MODE metadata and session configured with HandTrackingMode.BOTH.
 * Depth: type 10, chunked frames (<=1200 B per datagram), smooth depth map
 * quantised to uint16 millimetres + uint8 confidence, optional zlib, downsampled
 * to depthMaxWidth, at depthFps. Requires DepthEstimationMode.SMOOTH_ONLY.
 */
object AndroidXRXrSensors {
    private const val DEPTH_CHUNK = 1200
    private const val DEPTH_META = 22
    private var scope: CoroutineScope? = null
    @Volatile private var running = false

    @JvmStatic
    fun start(session: Session, headPose: Boolean, hands: Boolean): Boolean =
        start(session, headPose, hands, false, 128, 10, null)

    @JvmStatic
    fun start(session: Session, headPose: Boolean, hands: Boolean, context: Context?): Boolean =
        start(session, headPose, hands, false, 128, 10, context)

    @JvmStatic
    fun start(
        session: Session,
        headPose: Boolean,
        hands: Boolean,
        depth: Boolean,
        depthMaxWidth: Int,
        depthFps: Int,
        context: Context?,
    ): Boolean {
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
        if (depth) {
            s.launch {
                try {
                    val mono = DepthMap.mono(session)
                    val map = mono
                        ?: DepthMap.left(session)
                        ?: DepthMap.right(session)
                    if (map == null) {
                        AndroidXRSensors.xrError("depth", IllegalStateException("DepthMap mono/left/right all null"))
                        return@launch
                    }
                    val view = when {
                        mono != null -> 0
                        DepthMap.left(session) != null -> 1
                        else -> 2
                    }
                    AndroidXRSensors.xrLog("depth started view=$view fps=$depthFps maxWidth=$depthMaxWidth")
                    var frameId = 0
                    var lastError = 0L
                    val period = (1000 / depthFps.coerceIn(1, 60)).toLong()
                    while (isActive && running) {
                        try {
                            map.update()
                            val st = map.state.value
                            val smooth = st.smoothDepthMap
                            val raw = st.rawDepthMap
                            val depthBuf = smooth ?: raw
                            if (st.width > 0 && st.height > 0 && depthBuf != null) {
                                val conf = if (smooth != null) st.smoothConfidenceMap else st.rawConfidenceMap
                                sendDepth(frameId++, view, st.width, st.height, depthBuf, conf, depthMaxWidth)
                            }
                        } catch (e: Throwable) {
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastError > 2000) { lastError = now; AndroidXRSensors.xrError("depth", e) }
                        }
                        delay(period)
                    }
                } catch (e: Throwable) {
                    AndroidXRSensors.xrError("depth-loop", e)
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

    private fun sendDepth(
        frameId: Int,
        view: Int,
        width: Int,
        height: Int,
        depth: java.nio.FloatBuffer,
        confidence: java.nio.ByteBuffer?,
        maxWidth: Int,
    ) {
        val stride = maxOf(1, (width + maxWidth - 1) / maxWidth.coerceAtLeast(1))
        val outW = maxOf(1, width / stride)
        val outH = maxOf(1, height / stride)
        val pixels = outW * outH
        val hasConf = confidence != null
        val raw = ByteArray(pixels * 2 + if (hasConf) pixels else 0)
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN)
        val half = stride / 2
        for (y in 0 until outH) {
            val sy = minOf(height - 1, y * stride + half)
            for (x in 0 until outW) {
                val sx = minOf(width - 1, x * stride + half)
                val idx = sy * width + sx
                val m = try { depth.get(idx) } catch (e: Throwable) { 0f }
                val mm = if (m.isFinite() && m > 0f) (m * 1000f + 0.5f).toInt().coerceIn(0, 65535) else 0
                bb.putShort(mm.toShort())
            }
        }
        if (hasConf) {
            for (y in 0 until outH) {
                val sy = minOf(height - 1, y * stride + half)
                for (x in 0 until outW) {
                    val sx = minOf(width - 1, x * stride + half)
                    val idx = sy * width + sx
                    val c = try { confidence!!.get(idx) } catch (e: Throwable) { 0 }
                    bb.put(c)
                }
            }
        }
        var data = raw
        var zlib = false
        try {
            val def = Deflater(Deflater.BEST_SPEED)
            def.setInput(raw)
            def.finish()
            val bos = ByteArrayOutputStream(raw.size)
            val out = ByteArray(4096)
            while (!def.finished()) {
                val n = def.deflate(out)
                if (n > 0) bos.write(out, 0, n)
                if (n == 0 && !def.finished()) break
            }
            def.end()
            val compressed = bos.toByteArray()
            if (compressed.isNotEmpty() && compressed.size < raw.size) {
                data = compressed
                zlib = true
            }
        } catch (e: Throwable) {
            AndroidXRSensors.xrError("depth-zlib", e)
        }
        val chunks = (data.size + DEPTH_CHUNK - 1) / DEPTH_CHUNK
        if (chunks == 0) return
        val flags = 1 or (if (hasConf) 2 else 0) or (if (zlib) 4 else 0)
        val tNs = SystemClock.elapsedRealtimeNanos()
        for (ci in 0 until chunks) {
            val from = ci * DEPTH_CHUNK
            val to = minOf(data.size, from + DEPTH_CHUNK)
            val payload = ByteBuffer.allocate(DEPTH_META + (to - from)).order(ByteOrder.BIG_ENDIAN)
            payload.putInt(frameId)
            payload.putShort(ci.toShort())
            payload.putShort(chunks.toShort())
            payload.putShort(outW.toShort())
            payload.putShort(outH.toShort())
            payload.put(view.toByte())
            payload.put(flags.toByte())
            payload.putLong(tNs)
            payload.put(data, from, to - from)
            AndroidXRSensors.enqueuePacket(AndroidXRSensors.makePacket(AndroidXRSensors.TYPE_DEPTH.toInt(), payload.array()))
        }
        if (frameId % 30 == 0) {
            AndroidXRSensors.xrLog("depth frame=$frameId ${outW}x${outH} raw=${raw.size} sent=${data.size} zlib=$zlib chunks=$chunks")
        }
    }

    @JvmStatic
    fun stop() {
        running = false
        scope?.cancel()
        scope = null
    }
}
