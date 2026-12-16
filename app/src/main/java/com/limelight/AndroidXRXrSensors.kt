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
 * Depth: type 10, chunked frames (<=1200 B per datagram), each open eye's map
 * (view 1 = left, 2 = right; 0 = mono on non-stereo devices; 3 = camera2 DEPTH16
 * fallback) quantised to uint16 millimetres + uint8 confidence, optional zlib,
 * downsampled to depthMaxWidth, at depthFps. Both eyes are pumped every 33 ms.
 * Raw maps are chosen only when smooth is null, the all-zero first raw frame is
 * held back as warm-up, and confidence == 0 is sent as depth 0 (no range).
 * Requires android.permission.SCENE_UNDERSTANDING_FINE and a depth mode in the
 * session config (SMOOTH_ONLY or RAW_ONLY; SMOOTH_AND_RAW is SDK-refused).
 */
object AndroidXRXrSensors {
    private const val DEPTH_CHUNK = 1200
    private const val DEPTH_META = 22
    private const val DEPTH_PUMP_MS = 33L
    private var scope: CoroutineScope? = null
    @Volatile private var running = false
    @Volatile private var lastEyeLog = 0L
    /** True once a real XR depth frame has been handed to the sink (raw warm-up excluded). */
    @Volatile private var depthLive = false
    /** Shared across both eyes and the camera2 fallback so frame ids never collide. */
    private val depthFrameId = java.util.concurrent.atomic.AtomicInteger(0)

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
                    // Per-eye maps first: on the target device DepthMap.mono returns null and
                    // left/right are the two 320x320 maps. Keep whichever eyes actually open;
                    // a mono map is only tried when neither eye exists (non-stereo device).
                    val targets = ArrayList<EyeSource>()
                    for ((view, name) in listOf(1 to "left", 2 to "right")) {
                        val map = runCatching {
                            if (view == 1) DepthMap.left(session) else DepthMap.right(session)
                        }.onFailure {
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastEyeLog > 2000) {
                                lastEyeLog = now
                                AndroidXRSensors.xrError("depth-$name", it)
                            }
                        }.getOrNull()
                        if (map != null) targets.add(EyeSource(map, view, name))
                    }
                    if (targets.isEmpty()) {
                        val mono = runCatching { DepthMap.mono(session) }.onFailure {
                            AndroidXRSensors.xrError("depth-mono", it)
                        }.getOrNull()
                        if (mono != null) targets.add(EyeSource(mono, 0, "mono"))
                    }
                    if (targets.isEmpty()) {
                        AndroidXRSensors.xrError("depth", IllegalStateException(
                            "DepthMap left/right/mono all unavailable (no depth mode, no grant, or unsupported)"))
                        return@launch
                    }
                    val eyes = targets.joinToString(",") { it.name }
                    AndroidXRSensors.xrLog("depth started eyes=[$eyes] fps=${depthFps.coerceIn(1, 60)} maxWidth=$depthMaxWidth pumpMs=$DEPTH_PUMP_MS")
                    val sendIntervalNs = 1_000_000_000L / depthFps.coerceIn(1, 60)
                    var lastError = 0L
                    var delivered = 0
                    var warmups = 0
                    while (isActive && running) {
                        for (t in targets) {
                            try {
                                // update() drives the state flow; each eye is pumped on every pass.
                                t.map.update()
                                val st = t.map.state.value
                                if (st === t.lastState) continue
                                t.lastState = st
                                val smooth = st.smoothDepthMap
                                val raw = st.rawDepthMap
                                val depthBuf = smooth ?: raw ?: continue
                                val w = st.width
                                val h = st.height
                                if (w <= 0 || h <= 0) continue
                                // Raw maps need two updates before they deliver: the first update
                                // reads all-zero. Smooth delivers on the first update. Hold the
                                // all-zero raw frame back as warm-up instead of sending it as data.
                                if (smooth == null && isAllZero(depthBuf, w * h)) {
                                    warmups++
                                    continue
                                }
                                val now = SystemClock.elapsedRealtimeNanos()
                                if (now < t.nextSendNs) continue
                                t.nextSendNs = now + sendIntervalNs
                                // Raw maps carry the confidence the 0-means-no-depth rule is
                                // measured on. Smooth frames deliver on the first update and
                                // are read by range alone (their confidence is not relied on).
                                val conf = if (smooth != null) null else st.rawConfidenceMap
                                val grade = if (smooth != null) "smooth" else "raw"
                                sendDepth(depthFrameId.incrementAndGet(), t.view, w, h, depthBuf, conf, depthMaxWidth)
                                depthLive = true
                                delivered++
                                if (delivered == 1 || delivered % 30 == 0) {
                                    AndroidXRSensors.xrLog("depth frame=$delivered eye=${t.name} grade=$grade ${w}x${h} warmups=$warmups")
                                }
                            } catch (e: Throwable) {
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastError > 2000) { lastError = now; AndroidXRSensors.xrError("depth-${t.name}", e) }
                            }
                        }
                        delay(DEPTH_PUMP_MS)
                    }
                } catch (e: Throwable) {
                    AndroidXRSensors.xrError("depth-loop", e)
                }
            }
        }
        return true
    }

    private class EyeSource(val map: DepthMap, val view: Int, val name: String) {
        var lastState: DepthMap.State? = null
        var nextSendNs: Long = 0L
    }

    private fun isAllZero(buf: java.nio.FloatBuffer, count: Int): Boolean {
        val n = minOf(count, buf.limit())
        for (i in 0 until n) {
            if (buf.get(i) != 0f) return false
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
                // A confidence of 0 is "no depth", whatever range it carries: hole-filled raw
                // maps put far ranges under a 0 confidence, so it must not be sent as a range.
                val confZero = hasConf && (try { confidence!!.get(idx).toInt() and 0xFF } catch (e: Throwable) { 0 }) == 0
                bb.putShort((if (confZero) 0 else mm).toShort())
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

    /**
     * Sends one camera2 DEPTH16 frame (plain-Android depth fallback, view code 3).
     * The low 13 bits are millimetres; 0 and the all-ones mask mean "no reading".
     */
    @JvmStatic
    fun sendCameraDepth(width: Int, height: Int, samples: ShortArray, maxWidth: Int) {
        if (width <= 0 || height <= 0 || samples.size < width * height) return
        val metres = java.nio.FloatBuffer.allocate(width * height)
        for (i in 0 until width * height) {
            val v = (samples[i].toInt() and 0xFFFF) and 0x1FFF
            metres.put(if (v in 1 until 0x1FFF) v / 1000f else 0f)
        }
        metres.rewind()
        sendDepth(depthFrameId.incrementAndGet(), 3, width, height, metres, null, maxWidth)
        depthLive = true
    }

    @JvmStatic
    fun isDepthLive(): Boolean = depthLive

    @JvmStatic
    fun stop() {
        running = false
        depthLive = false
        depthFrameId.set(0)
        lastEyeLog = 0L
        scope?.cancel()
        scope = null
    }
}
