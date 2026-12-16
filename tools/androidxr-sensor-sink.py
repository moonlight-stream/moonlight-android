#!/usr/bin/env python3
"""Reference receiver for AndroidXRSensors (Android XR device -> host, UDP).

Usage:
  tools/androidxr-sensor-sink.py [--port 48020] [--bind ""] [--jsonl FILE] [--samples N] [--print]

Wire format (big-endian): "AXR1" magic (u32), version u8 (1), type u8, seq u32, payload.
  1 GYRO        device_timestamp_ns u64, x,y,z f32
  2 ACCEL       device_timestamp_ns u64, x,y,z f32
  3 ROTATION    device_timestamp_ns u64, qx,qy,qz,qw f32
  4 CLOCK_PING  t1_ns u64 (device clock)
  5 CLOCK_PONG  t1_ns u64, t2_ns u64 (host recv), t3_ns u64 (host send)  [host -> device]
  6 STATS       sent u64, dropped u64, clock_offset_ns i64, rtt_ns u64
  7 HEAD_POSE   t_ns u64, pos x,y,z f32, quat x,y,z,w f32
  8 DISPLAY     refresh_hz f32, width_px u32, height_px u32, density_dpi u32
  9 HAND        t_ns u64, hand u8, joint_count u8, reserved u16,
                joints: joint_type u8, pos x,y,z f32, quat x,y,z,w f32
 10 DEPTH_CHUNK frame_id u32, chunk_index u16, chunk_count u16, width u16, height u16,
                view u8 (0 mono, 1 left, 2 right, 3 camera2 DEPTH16), flags u8
                (1=u16 mm depth + u8 confidence, 2=confidence present, 4=zlib), t_ns u64,
                then chunk bytes (<=1200). Full frame layout: depth_mm u16 big-endian
                [width*height], confidence u8 [...]. When confidence is present a pixel with
                confidence == 0 is invalid regardless of its range (the sender already
                zeroes it; the sink applies the same rule defensively).
 11 INPUT     t_ns u64, kind u8 (0 key, 1 motion, 2 controller pose), flags u8
                (bit0 = joystick source class), source u32, device_id i32, then:
                key: action u8, repeat u16, key_code i32, meta_state u32, scan_code i32
                motion: action i32, meta_state u32, button_state u32, pointer_count u8,
                  axis_count u8, pointers {id i32, tool u8, x f32, y f32, pressure f32},
                  axes {axis u16, value f32}
                controller pose: controller_id u8, validity u8, position xyz f32,
                  rotation xyzw f32, angular_velocity xyz f32, linear_velocity xyz f32,
                  grip f32, trigger f32, buttons u32, touchpad x/y f32, touchpad_pressed u8
The sink answers every CLOCK_PING with a CLOCK_PONG from the same socket so the
device can compute offset = ((t2-t1)+(t3-t4))/2 and rtt = (t4-t1)-(t3-t2).
Device timestamps are nanoseconds since boot (monotonic), never wall-clock.
"""
import argparse
import array
import json
import os
import struct
import sys
import time
import zlib

MAGIC = 0x41585231
HDR = struct.Struct(">IBBI")
TYPES = {1: "gyro", 2: "accel", 3: "rotation", 4: "clock_ping", 5: "clock_pong", 6: "stats", 7: "head_pose", 8: "display", 9: "hand", 10: "depth_chunk", 11: "input"}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--bind", default="", help="bind address (default: all interfaces)")
    ap.add_argument("--port", type=int, default=48020)
    ap.add_argument("--jsonl", help="append samples as JSON lines to this file")
    ap.add_argument("--samples", type=int, default=0, help="exit after this many sample packets (0=run forever)")
    ap.add_argument("--print", action="store_true", help="print every sample")
    ap.add_argument("--depth-out", help="directory to write reassembled depth frames (.bin)")
    args = ap.parse_args()

    sock = __import__("socket").socket(__import__("socket").AF_INET, __import__("socket").SOCK_DGRAM)
    sock.bind((args.bind, args.port))
    print(f"sensor sink listening on port {args.port} (udp)" + (f", jsonl={args.jsonl}" if args.jsonl else ""))
    out = open(args.jsonl, "a", buffering=1) if args.jsonl else None
    total = {k: 0 for k in TYPES}
    samples = 0
    seen_seqs = set()
    first_seq = None
    max_seq = 0
    depth_frames = {}
    if args.depth_out:
        os.makedirs(args.depth_out, exist_ok=True)
    last_report = time.monotonic()
    try:
        while True:
            data, addr = sock.recvfrom(2048)
            if len(data) < 10:
                continue
            magic, ver, typ, seq = HDR.unpack_from(data, 0)
            if magic != MAGIC or ver != 1:
                continue
            total[typ] = total.get(typ, 0) + 1
            # Sequence is global across packet types; clock pings are sent from a
            # separate thread so arrival order can differ from sequence order.
            # Count true loss as (range covered) - (unique sequences received).
            if first_seq is None:
                first_seq = seq
            max_seq = max(max_seq, seq)
            seen_seqs.add(seq)
            p = data[10:]
            rec = None
            if typ == 1 and len(p) >= 20:
                t, x, y, z = struct.unpack_from(">Qfff", p)
                rec = {"type": "gyro", "seq": seq, "t_ns": t, "value": [x, y, z]}
            elif typ == 2 and len(p) >= 20:
                t, x, y, z = struct.unpack_from(">Qfff", p)
                rec = {"type": "accel", "seq": seq, "t_ns": t, "value": [x, y, z]}
            elif typ == 3 and len(p) >= 24:
                t, qx, qy, qz, qw = struct.unpack_from(">Qffff", p)
                rec = {"type": "rotation", "seq": seq, "t_ns": t, "value": [qx, qy, qz, qw]}
            elif typ == 6 and len(p) >= 32:
                sent, dropped, offset, rtt = struct.unpack_from(">QQqQ", p)
                rec = {"type": "stats", "seq": seq, "sent": sent, "dropped": dropped,
                       "clock_offset_ns": offset, "rtt_ns": rtt}
                print(f"device stats: sent={sent} dropped={dropped} clock_offset_ns={offset} rtt_ns={rtt}")
            elif typ == 7 and len(p) >= 36:
                t = struct.unpack_from(">Q", p, 0)[0]
                v = struct.unpack_from(">fffffff", p, 8)
                rec = {"type": "head_pose", "seq": seq, "t_ns": t,
                       "pos": list(v[:3]), "quat": list(v[3:7])}
            elif typ == 8 and len(p) >= 16:
                hz, w, h, dpi = struct.unpack_from(">fIII", p, 0)
                rec = {"type": "display", "seq": seq, "refresh_hz": hz, "width_px": w,
                       "height_px": h, "density_dpi": dpi}
                print(f"display: refresh_hz={hz:.2f} px={w}x{h} dpi={dpi}")
            elif typ == 9 and len(p) >= 12:
                t, hand, n, _ = struct.unpack_from(">QBBH", p, 0)
                off = 12
                joints = []
                for _i in range(n):
                    if off + 29 > len(p):
                        break
                    jt = p[off]
                    vals = struct.unpack_from(">fffffff", p, off + 1)
                    joints.append({"joint": jt, "pos": list(vals[:3]), "quat": list(vals[3:7])})
                    off += 29
                rec = {"type": "hand", "seq": seq, "t_ns": t,
                       "hand": "left" if hand == 0 else "right", "joints": joints}
            elif typ == 10 and len(p) >= 22:
                fid, cidx, ccount, w, h, view, flags, tns = struct.unpack_from(">IHHHHBBQ", p, 0)
                chunk = p[22:]
                key = (fid, view)
                fr = depth_frames.setdefault(key, {"meta": (cidx, ccount, w, h, view, flags, tns),
                                                   "chunks": {}, "seq": seq, "t": time.monotonic()})
                fr["chunks"][cidx] = chunk
                if len(fr["chunks"]) >= ccount:
                    full = b"".join(fr["chunks"].get(i, b"") for i in range(ccount))
                    depth_frames.pop(key, None)
                    if flags & 4:
                        try:
                            full = zlib.decompress(full)
                        except Exception as ex:
                            print("depth zlib error:", ex)
                            full = b""
                    n = w * h
                    if full and len(full) >= n * 2:
                        depth = array.array("H")
                        depth.frombytes(full[:n * 2])
                        if sys.byteorder == "little":
                            depth.byteswap()
                        conf = full[n * 2:n * 3] if (flags & 2) and len(full) >= n * 3 else b""
                        valid_count = 0
                        dropped_zero_conf = 0
                        dmin = None
                        dmax = None
                        dsum = 0
                        for i in range(n):
                            d = depth[i]
                            if d == 0:
                                continue
                            if conf and conf[i] == 0:
                                dropped_zero_conf += 1
                                continue
                            valid_count += 1
                            dsum += d
                            if dmin is None or d < dmin:
                                dmin = d
                            if dmax is None or d > dmax:
                                dmax = d
                        conf_mean = (sum(conf) / len(conf)) if conf else None
                        view_name = {0: "mono", 1: "left", 2: "right", 3: "camera2"}.get(view, str(view))
                        rec = {"type": "depth", "seq": seq, "frame_id": fid, "t_ns": tns,
                               "view": view_name,
                               "width": w, "height": h,
                               "valid_px": valid_count, "total_px": n,
                               "zero_conf_depth_px_dropped": dropped_zero_conf,
                               "depth_mm_min": dmin,
                               "depth_mm_max": dmax,
                               "depth_mm_mean": round(dsum / valid_count, 1) if valid_count else None,
                               "confidence_mean": round(conf_mean, 1) if conf_mean is not None else None}
                        if args.depth_out:
                            with open(os.path.join(args.depth_out, f"depth-{seq}-{fid}.bin"), "wb") as df:
                                df.write(full)
                        print("depth frame", fid, f"{w}x{h}", "view", view_name, "valid", valid_count, "/", n,
                              "dropped_zero_conf", dropped_zero_conf,
                              "mm range", rec["depth_mm_min"], rec["depth_mm_max"], "mean", rec["depth_mm_mean"],
                              "conf", rec["confidence_mean"])
                    else:
                        rec = {"type": "depth", "seq": seq, "frame_id": fid, "width": w, "height": h,
                               "error": "truncated"}
                else:
                    rec = None
                # expire incomplete frames
                nowm = time.monotonic()
                for k in [k for k, v in depth_frames.items() if nowm - v["t"] > 5.0]:
                    depth_frames.pop(k, None)
            elif typ == 11 and len(p) >= 18:
                t, kind, flags, source, device = struct.unpack_from(">QBBIi", p, 0)
                rec = {"type": "input", "seq": seq, "t_ns": t, "kind": kind,
                       "flags": flags, "source": source, "device_id": device,
                       "input": None}
                if kind == 0 and len(p) >= 33:
                    action, repeat, key_code, meta, scan = struct.unpack_from(">BHiIi", p, 18)
                    rec["input"] = {"kind": "key", "action": action, "repeat": repeat,
                                    "key_code": key_code, "meta_state": meta, "scan_code": scan}
                elif kind == 1 and len(p) >= 32:
                    action, meta, button, pc, ac = struct.unpack_from(">IiIBB", p, 18)
                    off = 32
                    if pc <= 10 and ac <= 64 and len(p) >= off + pc * 17 + ac * 6:
                        pointers = []
                        for _i in range(pc):
                            pid, tool, x, y, pressure = struct.unpack_from(">iBfff", p, off)
                            pointers.append({"pointer_id": pid, "tool_type": tool, "x": x,
                                             "y": y, "pressure": pressure})
                            off += 17
                        axes = []
                        for _i in range(ac):
                            axis, value = struct.unpack_from(">Hf", p, off)
                            axes.append({"axis": axis, "value": value})
                            off += 6
                        rec["input"] = {"kind": "motion", "action": action, "meta_state": meta,
                                        "button_state": button, "pointers": pointers, "axes": axes}
                elif kind == 2 and len(p) >= 93:
                    cid, validity = struct.unpack_from(">BB", p, 18)
                    vals = struct.unpack_from(">15f", p, 20)
                    buttons = struct.unpack_from(">I", p, 80)[0]
                    tx, ty = struct.unpack_from(">ff", p, 84)
                    pressed = p[92] != 0
                    rec["input"] = {"kind": "controller_pose", "controller_id": cid,
                                    "validity": validity,
                                    "position": list(vals[0:3]), "rotation": list(vals[3:7]),
                                    "angular_velocity": list(vals[7:10]),
                                    "linear_velocity": list(vals[10:13]),
                                    "grip": vals[13], "trigger": vals[14], "buttons": buttons,
                                    "touchpad_x": tx, "touchpad_y": ty, "touchpad_pressed": pressed}
            elif typ == 4 and len(p) >= 8:
                t1 = struct.unpack_from(">Q", p)[0]
                t2 = time.monotonic_ns()
                t3 = time.monotonic_ns()
                msg = struct.pack(">IBBIQQQ", MAGIC, 1, 5, seq, t1, t2, t3)
                sock.sendto(msg, addr)
            if rec is not None:
                samples += 1
                if out:
                    out.write(json.dumps(rec, separators=(",", ":")) + "\n")
                if args.print:
                    print(rec)
                if args.samples and samples >= args.samples:
                    break
            now = time.monotonic()
            if now - last_report >= 2.0:
                last_report = now
                covered = (max_seq - first_seq + 1) if first_seq is not None else 0
                missing = max(0, covered - len(seen_seqs))
                print("counts:", {TYPES.get(k, k): v for k, v in total.items() if v}, "missing:", missing)
    except KeyboardInterrupt:
        pass
    finally:
        if out:
            out.close()
        sock.close()


if __name__ == "__main__":
    main()
