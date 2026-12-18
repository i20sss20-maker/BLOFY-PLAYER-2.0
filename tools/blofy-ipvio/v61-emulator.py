"""BLOFY 61 emulator fixture and log verifier. No customer account or remote inputs."""
from collections import Counter
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from statistics import median
from threading import Thread
import os
import re
import shutil
import subprocess
import sys
import time

ROOT = Path(os.environ.get("RUNNER_TEMP", ".")) / "blofy61-fixture"
PACKAGE = "tv.blofy.player.v2.stream.test"
CASES = ["live", "movie", "episode"] * 20 + ["delayed", "denied"]


def prepare():
    # This workspace is destroyed after the test. The owner build never includes the harness.
    src = Path("ipvio/app/src")
    code = Path("java/com/ipvio/stream")
    main = src / "main" / code / "MainActivity.kt"
    marker = "setContent { App(pick) }"
    text = main.read_text()
    assert text.count(marker) == 1
    main.write_text(text.replace(marker, "setContent { V61LocalPlayer() }"))
    dst = src / "debug" / code
    dst.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(Path(__file__).with_name("V61LocalPlayer.kt"), dst / "V61LocalPlayer.kt")


def fixtures():
    ROOT.mkdir(exist_ok=True)
    cmd = ["ffmpeg", "-loglevel", "error", "-y"]
    subprocess.run(cmd + [
        "-f", "lavfi", "-i", "testsrc2=size=320x180:rate=24",
        "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000",
        "-t", "32", "-c:v", "libx264", "-profile:v", "baseline", "-preset", "ultrafast",
        "-pix_fmt", "yuv420p", "-g", "24", "-sc_threshold", "0", "-c:a", "aac",
        "-movflags", "+faststart", "test.mp4"
    ], cwd=ROOT, check=True)
    subprocess.run(cmd + [
        "-i", "test.mp4", "-c", "copy", "-f", "hls", "-hls_time", "1",
        "-hls_list_size", "0", "-hls_segment_filename", "part%d.ts", "index.m3u8"
    ], cwd=ROOT, check=True)
    assert all((ROOT / f"part{i}.ts").stat().st_size > 0 for i in range(32))


class LocalSource(BaseHTTPRequestHandler):
    requests = Counter()
    started = {}

    def log_message(self, *args):
        pass

    def do_GET(self):
        self.requests[self.path] += 1
        if re.fullmatch(r"/denied-\d+\.mp4", self.path):
            self.send_error(403)
            return
        if re.fullmatch(r"/live-\d+\.m3u8", self.path):
            now = time.monotonic()
            first = min(20, int(now - self.started.setdefault(self.path, now)))
            # Live window with no ENDLIST. Segments use real H.264 and AAC timestamps.
            playlist = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:1\n"
            playlist += f"#EXT-X-MEDIA-SEQUENCE:{first}\n"
            playlist += "".join(f"#EXTINF:1.000,\npart{i}.ts\n" for i in range(first, first + 12))
            data = playlist.encode()
            mime = "application/vnd.apple.mpegurl"
        elif re.fullmatch(r"/part\d{1,2}\.ts", self.path) and (ROOT / self.path[1:]).is_file():
            data = (ROOT / self.path[1:]).read_bytes()
            mime = "video/mp2t"
        elif re.fullmatch(r"/(movie|episode|delayed)-\d+\.mp4", self.path):
            if self.path.startswith("/delayed-"):
                time.sleep(.75)
            data = (ROOT / "test.mp4").read_bytes()
            mime = "video/mp4"
        else:
            self.send_error(404)
            return
        size = len(data)
        byte_range = re.fullmatch(r"bytes=(\d+)-(\d*)", self.headers.get("Range", ""))
        if byte_range:
            start = int(byte_range[1])
            end = min(int(byte_range[2] or size - 1), size - 1)
            if start > end:
                self.send_error(416)
                return
            data = data[start:end+1]
            self.send_response(206)
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        else:
            self.send_response(200)
        self.send_header("Content-Type", mime)
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        try:
            self.wfile.write(data)
        except (ConnectionResetError, BrokenPipeError):
            pass  # Media3 may cancel an open range during a seek or screen exit.


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=15).strip()


def verify(log):
    lines = re.findall(r"PASS id=(\d+) kind=(\w+) frame=(-?\d+) status=(\d+)", log)
    assert [(int(i), k) for i, k, _, _ in lines] == list(enumerate(CASES)), "Incomplete or duplicate cases"
    assert list(map(int, re.findall(r"RELEASE id=(\d+)", log))) == list(range(len(CASES)))
    for i, kind, frame, status in lines:
        path = f"/live-{i}.m3u8" if kind == "live" else f"/{kind}-{i}.mp4"
        hits = LocalSource.requests[path]
        assert hits > 0, f"Missing fixture request {i}"
        if kind == "denied":
            assert hits == 1 and status == "403" and frame == "-1"
        else:
            assert status == "0" and int(frame) >= (750 if kind == "delayed" else 0)
    for kind in ("live", "movie", "episode"):
        times = sorted(int(t) for _, k, t, _ in lines if k == kind)
        print(f"V61_EMULATOR kind={kind} success={len(times)}/20 medianMs={median(times)} p95Ms={times[18]}")
    print(f"DELAYED_FIRST_FRAME_MS={lines[-2][2]} HTTP_403_REQUESTS=1 RELEASES={len(lines)}")


def run():
    with ThreadingHTTPServer(("127.0.0.1", 18761), LocalSource) as server:
        Thread(target=server.serve_forever, daemon=True).start()
        adb("logcat", "-c")
        adb("shell", "am", "start", "-W", "--user", "0", "-n", f"{PACKAGE}/com.ipvio.stream.MainActivity")
        deadline = time.monotonic() + 360
        last = ""
        key_at = 0
        while time.monotonic() < deadline:
            log = adb("logcat", "-d", "-v", "raw", "-s", "BLOFY61-TEST:I", "*:S")
            if log != last:
                print(log.removeprefix(last).strip())
                last = log
            if "FAIL " in log or log.count("MISS ") >= 3 or not adb("shell", "pidof", PACKAGE):
                raise RuntimeError("Player instrumentation failed")
            if "DONE" in log:
                verify(log)
                server.shutdown()
                return
            for i in range(3):
                if f"PASS id={i} " in log and f"RELEASE id={i}\n" not in log + "\n" and time.monotonic() >= key_at:
                    adb("shell", "input", "keyevent", "KEYCODE_BACK")
                    key_at = time.monotonic() + 1
            time.sleep(.4)
        raise TimeoutError("Player test exceeded its deadline")


if __name__ == "__main__":
    {"prepare": prepare, "fixtures": fixtures, "run": run}[sys.argv[1]]()
