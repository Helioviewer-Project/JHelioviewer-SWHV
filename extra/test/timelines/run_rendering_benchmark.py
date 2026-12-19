#!/usr/bin/env python3
"""Benchmark the current chart renderer in an ANGLE pbuffer.

Run each device scale in a separate JVM. Outputs and the isolated JHV home
stay in --output.
Run ant compile first. No network access or normal user settings are used.
"""

import argparse
import os
import platform
import shutil
from pathlib import Path
import subprocess

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--output", type=Path, required=True)
parser.add_argument("--scale", type=int, choices=[1, 2], default=2, help="GL device scale (separate JVM per scale)")
parser.add_argument("--ffmpeg", type=Path, help="override the bundled encoder")
parser.add_argument("--workload", choices=["reduced", "full", "multicolor"], help="run only one fixture")
parser.add_argument("--playback", action="store_true", help="paced scene playback and paused chart input")
args = parser.parse_args()
root = Path(__file__).resolve().parents[3]
output = args.output.resolve()
output.mkdir(parents=True, exist_ok=False)
classes = output / "classes"
classes.mkdir()
classpath = os.pathsep.join([str(root / "bin"), str(root / "resources"), str(root / "lib"),
                            *(str(p) for p in sorted((root / "lib").rglob("*.jar")))])
saved_sources = output / "sources"
saved_sources.mkdir()
benchmark = root / "extra/test/timelines/TimelineRenderingBenchmark.java"
shutil.copy2(benchmark, saved_sources / benchmark.name)
java = root / "src/org/helioviewer/jhv"
for source in [java / "timelines/band/Band.java", java / "timelines/chart/TimelineChart.java",
               java / "opengl/GLChart.java", java / "opengl/GLTimeline.java", java / "timelines/draw/DrawController.java",
               java / "opengl/GLRenderTarget.java", java / "opengl/GLGrab.java", java / "movie/ExportWriter.java", *sorted((root / "resources/glsl").glob("chart.*"))]:
    shutil.copy2(source, saved_sources / source.name)
subprocess.run(["javac", "-cp", classpath, "-d", str(classes), str(benchmark)], check=True)
command = ["java", "--enable-native-access=ALL-UNNAMED", "-Djhv.benchmark.scale=" + str(args.scale), "-Djava.awt.headless=true", "-Duser.timezone=UTC", "-Duser.home=" + str(output / "home")]
if args.playback:
    command.append("-Djhv.benchmark.playback=true")
if args.workload:
    command.append("-Djhv.benchmark.workload=" + args.workload)
if args.ffmpeg and not args.playback:
    for path in (root / "lib/jhv").rglob("*"):
        if not path.is_file():
            continue
        dest = classes / "jhv" / path.relative_to(root / "lib/jhv")
        dest.parent.mkdir(parents=True, exist_ok=True)
        try:
            dest.symlink_to(path)
        except OSError:
            shutil.copy2(path, dest)
    system = {"Darwin": "macos", "Linux": "linux", "Windows": "windows"}[platform.system()]
    architecture = {"arm64": "arm64", "aarch64": "arm64", "x86_64": "amd64", "AMD64": "amd64"}[platform.machine()]
    override = classes / "jhv" / (system + "-" + architecture) / "ffmpeg"
    override.parent.mkdir(parents=True, exist_ok=True)
    if override.exists() or override.is_symlink():
        override.unlink()
    shutil.copyfile(args.ffmpeg, override)
    override.chmod(0o755)
command += ["-cp", os.pathsep.join([str(classes), classpath]),
            "org.helioviewer.jhv.timelines.band.TimelineRenderingBenchmark", str(output)]
with (output / "command.txt").open("w") as recorded:
    recorded.write("\n".join(command) + "\n")
with (output / "results.txt").open("w") as log:
    result = subprocess.run(command, cwd=root, stdout=log, stderr=subprocess.STDOUT)
print((output / "results.txt").read_text(), end="")
raise SystemExit(result.returncode)
