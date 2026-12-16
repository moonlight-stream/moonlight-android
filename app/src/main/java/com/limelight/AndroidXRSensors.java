package com.limelight;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * AndroidXRSensors — streams this Android XR device's motion telemetry to a host
 * over UDP. Reference receiver: tools/androidxr-sensor-sink.py.
 *
 * Wire format (all fields big-endian): "AXR1" magic (4 bytes), version u8 (=1),
 * type u8, sequence u32, then the payload for that type.
 *   1 GYRO      device timestamp ns (u64), x,y,z (3xf32)            -> 30 bytes
 *   2 ACCEL     device timestamp ns (u64), x,y,z (3xf32)            -> 30 bytes
 *   3 ROTATION  device timestamp ns (u64), qx,qy,qz,qw (4xf32)      -> 34 bytes
 *   4 CLOCK_PING  t1_ns (u64, device clock)                         -> 18 bytes
 *   5 CLOCK_PONG  t1_ns (u64), t2_ns (u64, host recv), t3_ns (u64, host send)
 *   6 STATS     sent u64, dropped u64, clock_offset_ns i64, rtt_ns u64
 *   7 HEAD_POSE t_ns u64, position x,y,z f32, rotation qx,qy,qz,qw f32 (Jetpack XR ArDevice, ~66 Hz)
 *   8 DISPLAY   refresh_hz f32, width_px u32, height_px u32, density_dpi u32 (sent on start)
 *   9 HAND      t_ns u64, hand u8 (0 left, 1 right), joint_count u8, reserved u16,
 *               joint_count * { joint_type u8 (HandJointType ordinal), pos x,y,z f32, quat x,y,z,w f32 } (~30 Hz)
 *  10 DEPTH     chunked depth frame (see AndroidXRXrSensors.sendDepth): meta = frame_id u32,
 *               chunk_index u16, chunk_count u16, width u16, height u16, view u8 (0 mono, 1 left,
 *               2 right, 3 camera2 DEPTH16 fallback), flags u8 (bit0 = depth u16 mm + confidence u8
 *               layout, bit1 = confidence present, bit2 = chunk data is zlib-compressed), t_ns u64,
 *               then chunk bytes (<=1200). Confidence 0 means no range and is sent as depth 0.
 * The host replies to CLOCK_PING (type 4) with CLOCK_PONG (type 5) from the same
 * UDP socket. Device timestamps are SensorEvent.timestamp / elapsedRealtimeNanos:
 * nanoseconds since boot, never wall-clock.
 */
public final class AndroidXRSensors {
    public static final int DEFAULT_PORT = 48020;
    private static final int MAGIC = 0x41585231; // "AXR1"
    public static final byte TYPE_GYRO = 1, TYPE_ACCEL = 2, TYPE_ROTATION = 3,
            TYPE_CLOCK_PING = 4, TYPE_CLOCK_PONG = 5, TYPE_STATS = 6,
            TYPE_HEAD_POSE = 7, TYPE_DISPLAY = 8, TYPE_HAND = 9, TYPE_DEPTH = 10;

    private static volatile boolean running;
    private static SensorManager sensorManager;
    private static DatagramSocket socket;
    private static InetAddress remote;
    private static int remotePort;
    private static final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(8192);
    private static final AtomicLong seq = new AtomicLong();
    private static final AtomicLong sent = new AtomicLong();
    private static final AtomicLong dropped = new AtomicLong();
    private static volatile long clockOffsetNs = 0;
    private static volatile long rttNs = 0;

    private AndroidXRSensors() {}

    public static boolean start(final Context ctx, final String host, final int port) {
        if (running) return true;
        final Context appCtx = ctx.getApplicationContext();
        Thread init = new Thread(new Runnable() {
            @Override public void run() { startInternal(appCtx, host, port); }
        }, "AndroidXRSensorInit");
        init.setDaemon(true);
        init.start();
        return true;
    }

    private static synchronized boolean startInternal(Context ctx, String host, int port) {
        if (running) return true;
        try {
            remote = InetAddress.getByName(host);
            remotePort = port > 0 ? port : DEFAULT_PORT;
            socket = new DatagramSocket();
            socket.connect(remote, remotePort);
            sensorManager = (SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE);
            if (sensorManager == null) {
                LimeLog.severe("ANDROIDXR_SENSOR no SensorManager");
                closeQuietly();
                return false;
            }
            final SensorEventListener listener = new SensorEventListener() {
                @Override public void onSensorChanged(SensorEvent event) {
                    if (!running) return;
                    int type = event.sensor.getType();
                    byte[] pkt;
                    if (type == Sensor.TYPE_GYROSCOPE) {
                        pkt = samplePacket(TYPE_GYRO, event.timestamp, event.values, 3);
                    } else if (type == Sensor.TYPE_ACCELEROMETER) {
                        pkt = samplePacket(TYPE_ACCEL, event.timestamp, event.values, 3);
                    } else if (type == Sensor.TYPE_GAME_ROTATION_VECTOR || type == Sensor.TYPE_ROTATION_VECTOR) {
                        pkt = samplePacket(TYPE_ROTATION, event.timestamp, event.values,
                                event.values.length >= 4 ? 4 : event.values.length);
                    } else {
                        return;
                    }
                    if (!queue.offer(pkt)) dropped.incrementAndGet();
                }
                @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
            };
            Sensor gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            Sensor accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            Sensor rot = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
            if (rot == null) rot = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            StringBuilder found = new StringBuilder();
            if (gyro != null) { sensorManager.registerListener(listener, gyro, SensorManager.SENSOR_DELAY_FASTEST); found.append("gyro "); }
            if (accel != null) { sensorManager.registerListener(listener, accel, SensorManager.SENSOR_DELAY_FASTEST); found.append("accel "); }
            if (rot != null) { sensorManager.registerListener(listener, rot, SensorManager.SENSOR_DELAY_GAME); found.append("rotation "); }
            LimeLog.info("ANDROIDXR_SENSOR start host=" + host + " port=" + remotePort + " sensors=" + (found.length() == 0 ? "none" : found.toString().trim()));
            running = true;
            try {
                android.hardware.display.DisplayManager dm = (android.hardware.display.DisplayManager)
                        ctx.getSystemService(Context.DISPLAY_SERVICE);
                android.view.Display disp = dm != null ? dm.getDisplay(android.view.Display.DEFAULT_DISPLAY) : null;
                android.view.Display.Mode mode = disp != null ? disp.getMode() : null;
                if (mode == null && disp != null) mode = disp.getMode();
                if (mode != null) {
                    ByteBuffer d = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN);
                    d.putFloat(mode.getRefreshRate());
                    d.putInt(mode.getPhysicalWidth());
                    d.putInt(mode.getPhysicalHeight());
                    d.putInt(ctx.getResources().getDisplayMetrics().densityDpi);
                    enqueuePacket(makePacket(TYPE_DISPLAY, d.array()));
                    LimeLog.info("ANDROIDXR_SENSOR display refreshHz=" + mode.getRefreshRate() + " px="
                            + mode.getPhysicalWidth() + "x" + mode.getPhysicalHeight());
                }
            } catch (Exception e) {
                LimeLog.warning("ANDROIDXR_SENSOR display info: " + e);
            }
            Thread sender = new Thread(new Runnable() {
                @Override public void run() {
                    while (running) {
                        try {
                            byte[] pkt = queue.poll(200, TimeUnit.MILLISECONDS);
                            if (pkt == null) continue;
                            socket.send(new DatagramPacket(pkt, pkt.length, remote, remotePort));
                            sent.incrementAndGet();
                        } catch (Exception e) {
                            if (running) {
                                dropped.incrementAndGet();
                                try { Thread.sleep(5); } catch (InterruptedException ie) { return; }
                            }
                        }
                    }
                }
            }, "AndroidXRSensorSender");
            sender.setDaemon(true);
            sender.start();
            Thread clock = new Thread(new Runnable() {
                @Override public void run() {
                    byte[] rbuf = new byte[64];
                    while (running) {
                        try {
                            long t1 = SystemClock.elapsedRealtimeNanos();
                            ByteBuffer b = ByteBuffer.allocate(18).order(ByteOrder.BIG_ENDIAN);
                            b.putInt(MAGIC).put((byte) 1).put(TYPE_CLOCK_PING)
                                    .putInt((int) seq.incrementAndGet()).putLong(t1);
                            byte[] pkt = b.array();
                            socket.send(new DatagramPacket(pkt, pkt.length, remote, remotePort));
                            long deadline = SystemClock.elapsedRealtimeNanos() + 300_000_000L;
                            socket.setSoTimeout(100);
                            while (running && SystemClock.elapsedRealtimeNanos() < deadline) {
                                try {
                                    DatagramPacket p = new DatagramPacket(rbuf, rbuf.length);
                                    socket.receive(p);
                                    if (p.getLength() >= 34) {
                                        ByteBuffer r = ByteBuffer.wrap(p.getData(), 0, p.getLength()).order(ByteOrder.BIG_ENDIAN);
                                        if (r.getInt() == MAGIC) {
                                            r.get();
                                            if (r.get() == TYPE_CLOCK_PONG) {
                                                r.getInt();
                                                long rt1 = r.getLong(), rt2 = r.getLong(), rt3 = r.getLong();
                                                long t4 = SystemClock.elapsedRealtimeNanos();
                                                rttNs = (t4 - rt1) - (rt3 - rt2);
                                                clockOffsetNs = ((rt2 - rt1) + (rt3 - t4)) / 2;
                                                break;
                                            }
                                        }
                                    }
                                } catch (SocketTimeoutException te) {
                                    // keep waiting until the 300 ms reply window ends
                                }
                            }
                            Thread.sleep(1500);
                        } catch (InterruptedException ie) {
                            return;
                        } catch (Exception e) {
                            if (running) {
                                try { Thread.sleep(200); } catch (InterruptedException ie) { return; }
                            }
                        }
                    }
                }
            }, "AndroidXRSensorClock");
            clock.setDaemon(true);
            clock.start();
            Thread stats = new Thread(new Runnable() {
                @Override public void run() {
                    while (running) {
                        try { Thread.sleep(5000); } catch (InterruptedException ie) { return; }
                        if (!running) break;
                        try {
                            ByteBuffer b = ByteBuffer.allocate(46).order(ByteOrder.BIG_ENDIAN);
                            b.putInt(MAGIC).put((byte) 1).put(TYPE_STATS).putInt((int) seq.incrementAndGet())
                                    .putLong(sent.get()).putLong(dropped.get()).putLong(clockOffsetNs).putLong(rttNs);
                            byte[] pkt = b.array();
                            socket.send(new DatagramPacket(pkt, pkt.length, remote, remotePort));
                            LimeLog.info("ANDROIDXR_SENSOR sent=" + sent.get() + " dropped=" + dropped.get()
                                    + " clockOffsetNs=" + clockOffsetNs + " rttNs=" + rttNs);
                        } catch (Exception e) {
                            // receiver gone; keep sampling, sender will count drops
                        }
                    }
                }
            }, "AndroidXRSensorStats");
            stats.setDaemon(true);
            stats.start();
            return true;
        } catch (Exception e) {
            LimeLog.severe("ANDROIDXR_SENSOR start failed: " + e);
            closeQuietly();
            return false;
        }
    }

    /** Build a full packet (header + payload) using the shared sequence counter. */
    public static byte[] makePacket(int type, byte[] payload) {
        ByteBuffer b = ByteBuffer.allocate(10 + payload.length).order(ByteOrder.BIG_ENDIAN);
        b.putInt(MAGIC).put((byte) 1).put((byte) type).putInt((int) seq.incrementAndGet());
        b.put(payload);
        return b.array();
    }

    /** Queue a packet for the UDP sender thread. */
    public static void enqueuePacket(byte[] pkt) {
        if (!running) return;
        if (!queue.offer(pkt)) dropped.incrementAndGet();
    }

    public static void xrError(String where, Throwable t) {
        LimeLog.warning("ANDROIDXR_XR error " + where + ": " + t);
    }

    public static void xrLog(String msg) {
        LimeLog.info("ANDROIDXR_XR " + msg);
    }

    public static boolean isRunning() {
        return running;
    }

    private static byte[] samplePacket(byte type, long timestampNs, float[] values, int n) {
        ByteBuffer b = ByteBuffer.allocate(10 + 8 + n * 4).order(ByteOrder.BIG_ENDIAN);
        b.putInt(MAGIC).put((byte) 1).put(type).putInt((int) seq.incrementAndGet());
        b.putLong(timestampNs);
        for (int i = 0; i < n; i++) b.putFloat(values[i]);
        return b.array();
    }

    public static synchronized void stop() {
        if (!running) return;
        running = false;
        closeQuietly();
        LimeLog.info("ANDROIDXR_SENSOR stopped sent=" + sent.get() + " dropped=" + dropped.get());
    }

    private static void closeQuietly() {
        try { if (socket != null) socket.close(); } catch (Exception e) { /* ignore */ }
        socket = null;
    }
}
