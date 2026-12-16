package com.limelight

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import java.nio.ByteOrder
import java.util.concurrent.Executor

/**
 * AndroidXRCameraDepth — camera2's DEPTH16 stream, the plain-Android depth
 * door (no XR session needed; needs only android.permission.CAMERA).
 *
 * Used as fallback/telemetry next to the Jetpack XR depth maps:
 *  - the target device exposes one DEPTH16 camera (id 11, 160x160, depth
 *    output capability); frames carry millimetres in the low 13 bits of a
 *    little-endian short, 0 and 0x1FFF mean no reading;
 *  - the platform refuses opens while doffed/backgrounded, so startIfIdle()
 *    is called on resume and stop() on stop/destroy; it streams beside a live
 *    full-space session when worn;
 *  - every 4th frame is handed to the sink (view code 3) via
 *    AndroidXRXrSensors.sendCameraDepth; the first frames log validity/range;
 *  - no grant, no DEPTH16 camera, or an open refusal just logs and returns.
 */
class AndroidXRCameraDepth(
    private val context: Context,
    private val maxWidth: Int,
) {
    @Volatile private var probing = false
    private var device: CameraDevice? = null
    private var reader: ImageReader? = null
    private var looperThread: HandlerThread? = null
    private var frames = 0

    /** One probe at a time; skipped while a stream is up or the grant is missing. */
    fun startIfIdle() {
        if (probing || device != null) return
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            AndroidXRSensors.xrLog("camera2 depth: CAMERA permission not granted; fallback unavailable")
            return
        }
        probing = true
        Thread({
            try {
                probe()
            } catch (t: Throwable) {
                AndroidXRSensors.xrError("camera2-depth", t)
            } finally {
                probing = false
            }
        }, "camera-depth-probe").start()
    }

    /** Drop the camera; safe to call repeatedly and from any lifecycle callback. */
    fun stop() {
        try { reader?.close() } catch (_: Throwable) {}
        try { device?.close() } catch (_: Throwable) {}
        reader = null
        device = null
        try { looperThread?.quitSafely() } catch (_: Throwable) {}
        looperThread = null
        frames = 0
    }

    private fun probe() {
        val manager = context.getSystemService(CameraManager::class.java) ?: run {
            AndroidXRSensors.xrLog("camera2 depth: no CameraManager")
            return
        }
        var depthCam: String? = null
        var depthSizes: Array<android.util.Size>? = null
        for (id in manager.cameraIdList) {
            try {
                val c = manager.getCameraCharacteristics(id)
                val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf()
                val hasDepth = caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT)
                if (hasDepth) {
                    val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    val sizes = try { map?.getOutputSizes(ImageFormat.DEPTH16) } catch (_: Throwable) { null }
                    if (sizes != null && sizes.isNotEmpty()) {
                        depthCam = id
                        depthSizes = sizes
                    }
                    AndroidXRSensors.xrLog("camera2 depth: camera[$id] depthCap=true sizes=" +
                        (sizes?.joinToString(" ") { "${it.width}x${it.height}" } ?: "-"))
                }
            } catch (t: Throwable) {
                AndroidXRSensors.xrLog("camera2 depth: camera[$id] unavailable (${t.javaClass.simpleName})")
            }
        }
        val id = depthCam ?: run {
            AndroidXRSensors.xrLog("camera2 depth: no DEPTH16 camera on this device")
            return
        }
        val size = depthSizes!!.minBy { it.width * it.height }
        stream(manager, id, size)
    }

    private fun stream(manager: CameraManager, id: String, size: android.util.Size) {
        // HandlerThread.looper is null until the thread starts its loop.
        val thread = HandlerThread("camera-depth").also { it.start() }
        var looper = thread.looper
        var waited = 0
        while (looper == null && waited < 1000) {
            Thread.sleep(10)
            waited += 10
            looper = thread.looper
        }
        if (looper == null) {
            AndroidXRSensors.xrLog("camera2 depth: looper never started")
            thread.quitSafely()
            return
        }
        looperThread = thread
        val executor = Executor { r -> Handler(looper).post(r) }
        val handler = Handler(looper)
        try {
            manager.openCamera(id, executor, object : CameraDevice.StateCallback() {
                override fun onOpened(dev: CameraDevice) {
                    device = dev
                    try {
                        val r = ImageReader.newInstance(size.width, size.height, ImageFormat.DEPTH16, 4)
                        reader = r
                        r.setOnImageAvailableListener({ source ->
                            val img = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                            try {
                                onFrame(img)
                            } finally {
                                img.close()
                            }
                        }, handler)
                        dev.createCaptureSession(listOf(r.surface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(s: CameraCaptureSession) {
                                    try {
                                        val req = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                                        req.addTarget(r.surface)
                                        s.setRepeatingRequest(req.build(), null, null)
                                        AndroidXRSensors.xrLog("camera2 depth: stream started ${size.width}x${size.height} camera=$id")
                                    } catch (t: Throwable) {
                                        AndroidXRSensors.xrError("camera2-depth-request", t)
                                        stop()
                                    }
                                }

                                override fun onConfigureFailed(s: CameraCaptureSession) {
                                    AndroidXRSensors.xrLog("camera2 depth: session configure FAILED")
                                    stop()
                                }
                            }, null)
                    } catch (t: Throwable) {
                        AndroidXRSensors.xrError("camera2-depth-session", t)
                        stop()
                    }
                }

                override fun onDisconnected(dev: CameraDevice) {
                    AndroidXRSensors.xrLog("camera2 depth: disconnected")
                    stop()
                }

                override fun onError(dev: CameraDevice, error: Int) {
                    AndroidXRSensors.xrLog("camera2 depth: open error=$error")
                    stop()
                }
            })
        } catch (t: Throwable) {
            AndroidXRSensors.xrError("camera2-depth-open", t)
            stop()
        }
    }

    private fun onFrame(img: Image) {
        val w = img.width
        val h = img.height
        val buf = img.planes[0].buffer
        buf.order(ByteOrder.LITTLE_ENDIAN).rewind()
        val shorts = ShortArray(w * h)
        buf.asShortBuffer().get(shorts)
        frames++
        if (frames <= 2) logFrame(w, h, shorts)
        // Every fourth frame (~7 fps at the camera's ~30) reaches the sink.
        if (frames % 4 == 1) {
            AndroidXRXrSensors.sendCameraDepth(w, h, shorts, maxWidth)
        }
    }

    private fun logFrame(w: Int, h: Int, samples: ShortArray) {
        var min = Int.MAX_VALUE
        var max = -1
        var sum = 0L
        var n = 0
        for (raw in samples) {
            val v = (raw.toInt() and 0xFFFF) and 0x1FFF
            if (v in 1 until 0x1FFF) {
                if (v < min) min = v
                if (v > max) max = v
                sum += v
                n++
            }
        }
        AndroidXRSensors.xrLog("camera2 depth frame: ${w}x${h} valid=$n/${samples.size} " +
            "range=${if (n > 0) "$min..${max}mm" else "-"} mean=${if (n > 0) sum / n else -1}mm")
    }
}
