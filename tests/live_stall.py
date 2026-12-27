"""Run on an emulator with the offline lab APK installed. Requires adb and ffmpeg."""
from pathlib import Path
import base64
import re
import subprocess
import sys
import time

PACKAGE = "dev.qingying.viewer.lab"


def run(serial):
    if not re.fullmatch(r"emulator-\d+", serial):
        raise SystemExit("Specify a lab emulator serial")
    adb = ["adb", "-s", serial]
    sample = Path(__file__).resolve().parents[1] / "app/src/lab/res/raw/testpattern_320x180.mp4"
    for fmt, suffix in (("flv", "flv"), ("mpegts", "ts")):
        # Supply enough frames for a decoder while staying below the live startup buffer (350 ms).
        timing = ["-itsscale", "0.25"] if fmt == "flv" else []
        data = subprocess.check_output([
            "ffmpeg", "-loglevel", "error", *timing, "-i", str(sample), "-an", "-frames:v", "10",
            "-c:v", "copy", "-f", fmt, "pipe:1",
        ])
        # Pipe directly into the lab's own sandbox, with no media in shared storage.
        # Some Windows adb versions truncate binary standard input at a control character.
        for offset in range(0, len(data), 2048):
            chunk = base64.b64encode(data[offset:offset+2048]).decode("ascii")
            redirect = ">>" if offset else ">"
            command = f"run-as {PACKAGE} sh -c 'echo {chunk} | base64 -d {redirect} sample.{suffix}'"
            subprocess.run(adb + ["shell", command], check=True, timeout=10)
        copied = subprocess.check_output(adb + ["exec-out", "run-as", PACKAGE, "cat", "sample." + suffix])
        if copied != data:
            raise SystemExit("Incomplete live fixture")

    def shell(*args):
        return subprocess.check_output(adb + ["shell", *args], encoding="utf8", errors="replace").strip()

    shell("am", "start", "-W", "-S", "-n", PACKAGE + "/dev.qingying.viewer.MainActivity",
          "--ez", "testLiveStall", "true")
    pid = shell("pidof", PACKAGE)
    seen = 0
    for _ in range(90):
        lines = subprocess.check_output(adb + ["logcat", "-d", "--pid=" + pid, "-s",
                                        "QYLiveStall:I", "AndroidRuntime:E", "*:S"],
                                        encoding="utf8", errors="replace").splitlines()
        for line in lines[seen:]:
            print(line, flush=True)
        seen = len(lines)
        if any("QYLiveStall" in line and "PASS " in line for line in lines):
            return
        if any("FATAL EXCEPTION" in line for line in lines):
            break
        time.sleep(1)
    raise SystemExit("Live recovery lab failed")


if __name__ == "__main__":
    run(sys.argv[1])
