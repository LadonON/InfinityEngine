"""Capture a named Minecraft window and review the fight at regular and event times."""
import argparse
import json
import math
import os
import subprocess
import time
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw


def capture(folder, title, fps, seconds):
    if os.name != "nt":
        raise ValueError("Window capture requires Windows. Use sheets with an existing fight.mp4.")
    if not title.lower().startswith("minecraft"):
        raise ValueError("Supply the exact Minecraft window title")
    folder.mkdir(parents=True, exist_ok=True)
    video = folder / "fight.mp4"
    state = folder / "capture.json"
    if state.exists() or video.exists() or (folder / "stop").exists():
        raise ValueError("Use a new recording directory")
    command = ["ffmpeg", "-hide_banner", "-loglevel", "error", "-n",
               "-f", "gdigrab", "-draw_mouse", "0", "-framerate", str(fps), "-i", "title=" + title,
               "-t", str(seconds), "-an", "-vf", "pad=ceil(iw/2)*2:ceil(ih/2)*2",
               "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p",
               "-movflags", "+faststart", str(video)]
    with subprocess.Popen(command, stdin=subprocess.PIPE) as proc:
        metadata = {"start_epoch": time.time(), "fps": fps, "active": True}
        state.write_text(json.dumps(metadata), encoding="utf-8")
        print(f"Recording to {video}. Stop with infinity mobtool record stop \"{folder}\"", flush=True)
        try:
            while proc.poll() is None and not (folder / "stop").exists():
                time.sleep(.05)
        finally:
            if proc.poll() is None:
                try:
                    proc.communicate(input=b"q\n", timeout=10)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait()
            metadata.update(active=False, exit_code=proc.returncode)
            state.write_text(json.dumps(metadata), encoding="utf-8")
    if proc.returncode:
        raise ValueError("Capture failed. Check the window title and FFmpeg gdigrab support.")


def control(folder, event):
    state = json.loads((folder / "capture.json").read_text(encoding="utf-8"))
    if not state["active"]:
        raise ValueError("No active recording")
    if event is None:
        (folder / "stop").touch()
    else:
        marker = {"seconds": time.time() - state["start_epoch"], "event": event}
        with (folder / "markers.jsonl").open("a", encoding="utf-8") as out:
            out.write(json.dumps(marker) + "\n")


def read_events(folder, path):
    markers = folder / "markers.jsonl"
    events = [json.loads(line) for line in markers.read_text(encoding="utf-8").splitlines()] if markers.exists() else []
    if path:
        data = path.read_text(encoding="utf-8-sig")
        rows = [json.loads(line) for line in data.splitlines() if line.strip()] if path.suffix == ".jsonl" else json.loads(data)
        state = folder / "capture.json"
        origin = json.loads(state.read_text(encoding="utf-8"))["start_epoch"] if state.exists() else None
        for row in rows:
            if row["event"] in {"strike", "jump", "dodge", "spawn", "quit"}:
                continue
            if origin is not None and "time" in row:
                row["seconds"] = float(row["time"]) - origin
                if row["seconds"] < 0:
                    continue
            if "seconds" not in row:
                raise ValueError("Provide seconds relative to recording or a matching capture.json")
            events.append(row)
    return events


def timeline(events, fps):
    labels = {}
    for event in events:
        t = float(event["seconds"])
        if t < 0 or not math.isfinite(t):
            raise ValueError("Invalid event time")
        for dt in (-.1, 0, .1):
            index = round((t + dt) * fps)
            if index >= 0:
                suffix = f" {dt:+.1f}s" if dt else ""
                labels.setdefault(index, []).append(str(event["event"]) + suffix)
    return labels


def sheets(folder, events, rate):
    video = folder / "fight.mp4"
    source = subprocess.check_output(["ffprobe", "-v", "error", "-select_streams", "v:0",
                                      "-show_entries", "stream=avg_frame_rate", "-of", "csv=p=0", str(video)])
    num, den = map(int, source.strip().split(b"/"))
    if num <= 0 or den <= 0:
        raise ValueError("Unknown frame rate")
    fps = num / den
    labels = timeline(events, fps)
    w, h = 384, 216
    command = ["ffmpeg", "-v", "error", "-i", str(video), "-vf",
               f"fps={num}/{den},scale={w}:{h}:force_original_aspect_ratio=decrease,pad={w}:{h}:(ow-iw)/2:(oh-ih)/2",
               "-pix_fmt", "rgb24", "-f", "rawvideo", "-"]
    report = {"fps": fps, "events": events, "flags": [], "sheets": []}
    previous = None
    still = count = frame = 0
    interval = max(1, round(fps / rate))
    with subprocess.Popen(command, stdout=subprocess.PIPE) as proc:
        while data := proc.stdout.read(w * h * 3):
            if len(data) != w * h * 3:
                raise ValueError("Incomplete video frame")
            t = frame / fps
            rgb = np.frombuffer(data, dtype=np.uint8).reshape(h, w, 3)
            sample = rgb[::4, ::4].astype(np.int16)
            note = ""
            if previous is not None:
                delta = float(np.abs(sample - previous).mean())
                still = still + 1 if delta < .35 else 0
                if delta > 30:
                    note = "abrupt change"
                elif still == max(1, round(fps * .5)):
                    note = "possible freeze"
                if note:
                    report["flags"].append({"seconds": t, "reason": note, "difference": delta})
            previous = sample
            if frame % interval == 0 or frame in labels or note:
                cell = count % 12
                if cell == 0:
                    sheet = Image.new("RGB", (3 * w, 4 * (h + 32)), "#101927")
                    draw = ImageDraw.Draw(sheet)
                    report["sheets"].append(f"frames-{len(report['sheets'])+1:03d}.png")
                x, y = cell % 3 * w, cell // 3 * (h + 32)
                sheet.paste(Image.frombytes("RGB", (w, h), data), (x, y))
                caption = " / ".join(labels.get(frame, []) + ([note] if note else []))
                draw.text((x+10, y+h+8), f"{t:07.3f}s   {caption[:48]}", fill="#ffbf73" if caption else "white")
                if cell == 11:
                    sheet.save(folder / report["sheets"][-1])
                count += 1
            frame += 1
        if proc.wait() or not count:
            raise ValueError("No complete video available")
    if count % 12:
        sheet.save(folder / report["sheets"][-1])
    report.update(frames=frame, duration=frame / fps, selected=count)
    (folder / "video-report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    return report


def main(argv=None):
    parser = argparse.ArgumentParser(prog="infinity mobtool record", description=__doc__)
    sub = parser.add_subparsers(dest="action", required=True)
    for name in ("start", "stop", "mark", "sheets"):
        p = sub.add_parser(name)
        p.add_argument("folder", type=Path)
        if name == "start":
            p.add_argument("--title", required=True)
            p.add_argument("--fps", type=int, choices=range(1, 61), default=30, metavar="1..60")
            p.add_argument("--seconds", type=int, choices=range(1, 1801), default=180, metavar="1..1800")
        if name == "mark":
            p.add_argument("event")
        if name in ("start", "sheets"):
            p.add_argument("--events", type=Path, help="combat.json, events.jsonl or JSON array of seconds and event fields")
            p.add_argument("--rate", type=int, choices=range(1, 61), default=3, metavar="1..60")
    args = parser.parse_args(argv)
    try:
        if args.action in ("stop", "mark"):
            control(args.folder, getattr(args, "event", None))
        else:
            if args.action == "start":
                capture(args.folder, args.title, args.fps, args.seconds)
            report = sheets(args.folder, read_events(args.folder, args.events), args.rate)
            print(f"{report['selected']} frames, {len(report['flags'])} possible issues")
            print(args.folder / "video-report.json")
    except (OSError, ValueError, KeyError, TypeError, subprocess.CalledProcessError) as error:
        parser.error(str(error))
    return 0

