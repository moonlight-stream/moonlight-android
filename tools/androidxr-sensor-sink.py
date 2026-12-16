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
The sink answers every CLOCK_PING with a CLOCK_PONG from the same socket so the
device can compute offset = ((t2-t1)+(t3-t4))/2 and rtt = (t4-t1)-(t3-t2).
Device timestamps are nanoseconds since boot (monotonic), never wall-clock.
"""
import argparse
import json
import struct
import time

MAGIC = 0x41585231
HDR = struct.Struct(">IBBI")
TYPES = {1: "gyro", 2: "accel", 3: "rotation", 4: "clock_ping", 5: "clock_pong", 6: "stats"}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--bind", default="", help="bind address (default: all interfaces)")
    ap.add_argument("--port", type=int, default=48020)
    ap.add_argument("--jsonl", help="append samples as JSON lines to this file")
    ap.add_argument("--samples", type=int, default=0, help="exit after this many sample packets (0=run forever)")
    ap.add_argument("--print", action="store_true", help="print every sample")
    args = ap.parse_args()

    sock = __import__("socket").socket(__import__("socket").AF_INET, __import__("socket").SOCK_DGRAM)
    sock.bind((args.bind, args.port))
    print(f"sensor sink listening on port {args.port} (udp)" + (f", jsonl={args.jsonl}" if args.jsonl else ""))
    out = open(args.jsonl, "a", buffering=1) if args.jsonl else None
    total = {k: 0 for k in TYPES}
    samples = 0
    last_seq = None
    gaps = 0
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
            if last_seq is not None:
                d = (seq - last_seq) & 0xFFFFFFFF
                if d != 1:
                    gaps += d - 1
            last_seq = seq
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
                print("counts:", {TYPES.get(k, k): v for k, v in total.items() if v}, "gaps:", gaps)
    except KeyboardInterrupt:
        pass
    finally:
        if out:
            out.close()
        sock.close()


if __name__ == "__main__":
    main()
