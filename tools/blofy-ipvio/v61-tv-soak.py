"""BLOFY 61 emulator fixture and log verifier. No customer account or remote inputs."""
from collections import Counter
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Thread
import os
import re
import shutil
import subprocess
import sys
import time

ROOT = Path(os.environ.get("RUNNER_TEMP", ".")) / "blofy61-tv-soak"
PACKAGE = "tv.blofy.player.v2.stream.test"


def prepare():
    # This workspace is destroyed after the test. The owner build never includes the harness.
    src = Path("ipvio/app/src")
    code = Path("java/com/ipvio/stream")
    main = src / "main" / code / "MainActivity.kt"
    marker = "setContent { App(pick) }"
    text = main.read_text()
    assert text.count(marker) == 1
    main.write_text(text.replace(marker, "setContent { V61TvSoak() }"))
    dst = src / "debug" / code
    dst.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(Path(__file__).with_name("V61TvSoak.kt"), dst / "V61TvSoak.kt")


def fixtures():
    ROOT.mkdir(exist_ok=True)
    cmd = ["ffmpeg", "-loglevel", "error", "-y"]
    # Generate timestamps for all frames so there are no ad hoc seek or playlist loops.
    subprocess.run(cmd + [
        "-f", "lavfi", "-i", "testsrc2=size=256x144:rate=15",
        "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000",
        "-t", "780", "-c:v", "libx264", "-profile:v", "baseline", "-preset", "ultrafast",
        "-b:v", "120k", "-pix_fmt", "yuv420p", "-g", "15", "-sc_threshold", "0",
        "-c:a", "aac", "-b:a", "48k", "-movflags", "+faststart", "steady.mp4"
    ], cwd=ROOT, check=True)
    subprocess.run(cmd + [
        "-i", "steady.mp4", "-t", "150", "-c", "copy", "-f", "hls", "-hls_time", "1",
        "-hls_list_size", "0", "-hls_segment_filename", "part%d.ts", "recovery.m3u8"
    ], cwd=ROOT, check=True)
    assert (ROOT / "part40.ts").stat().st_size > 0


class LocalSource(BaseHTTPRequestHandler):
    requests = Counter()
    interrupted = False
    resumed = False

    def log_message(self, *args):
        pass

    def do_GET(self):
        if not re.fullmatch(r"/(steady\.mp4|recovery\.m3u8|part\d{1,3}\.ts)", self.path):
            self.send_error(404)
            return
        self.requests[self.path] += 1
        path = ROOT / self.path[1:]
        if self.path == "/part40.ts" and self.requests[self.path] == 1:
            # Eight seconds are available after the initial 32s seek. Give the decoder
            # time to output frames, then inject a single transient segment failure.
            time.sleep(3)
            LocalSource.interrupted = True
            self.send_error(503)
            return
        if self.path == "/part40.ts" and LocalSource.interrupted:
            LocalSource.resumed = True
        size = path.stat().st_size
        start, end = 0, size-1
        byte_range = re.fullmatch(r"bytes=(\d+)-(\d*)", self.headers.get("Range", ""))
        if byte_range:
            start = int(byte_range[1])
            end = min(int(byte_range[2] or size - 1), size - 1)
            if start > end:
                self.send_error(416)
                return
            self.send_response(206)
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        else:
            self.send_response(200)
        self.send_header("Content-Type", {".mp4":"video/mp4", ".m3u8":"application/vnd.apple.mpegurl",
                                         ".ts":"video/mp2t"}[path.suffix])
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Content-Length", str(end - start + 1))
        self.end_headers()
        try:
            with path.open("rb") as stream:
                stream.seek(start)
                remaining = end-start+1
                while remaining > 0:
                    block = stream.read(min(65536, remaining))
                    if not block:
                        break
                    self.wfile.write(block)
                    remaining -= len(block)
        except (ConnectionResetError, BrokenPipeError):
            pass


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True, timeout=20).strip()


def run():
    with ThreadingHTTPServer(("127.0.0.1", 18762), LocalSource) as server:
        Thread(target=server.serve_forever, daemon=True).start()
        adb("logcat", "-c")
        adb("shell", "am", "start", "-W", "--user", "0", "-n", f"{PACKAGE}/com.ipvio.stream.MainActivity")
        deadline = time.monotonic() + 840
        last = ""
        observed = set()
        while time.monotonic() < deadline:
            log = adb("logcat", "-d", "-v", "raw", "-s", "BLOFY61-TV:I", "*:S")
            if log != last:
                print(log.removeprefix(last).strip())
                last = log
            observed.update(log.splitlines())
            if "FAIL " in log or not adb("shell", "pidof", PACKAGE):
                raise RuntimeError("TV soak failed")
            if "DONE" in log:
                assert LocalSource.interrupted and LocalSource.resumed
                assert LocalSource.requests["/steady.mp4"] > 0
                assert LocalSource.requests["/part40.ts"] in range(2, 5)
                for prefix in ("CATALOG rows=295049 ", "PASS steady ", "PASS recovery ", "PASS resume "):
                    assert any(line.startswith(prefix) for line in observed), prefix
                print("TV_SOAK_DONE=true FAULT_HTTP_503=1 RETRIEVED_AFTER_FAULT=true")
                server.shutdown()
                return
            time.sleep(2)
        raise TimeoutError("Player test exceeded its deadline")


if __name__ == "__main__":
    {"prepare": prepare, "fixtures": fixtures, "run": run}[sys.argv[1]]()
