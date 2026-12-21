#!/usr/bin/env python3
"""Run JHV regression suites. Defaults to offline checks without a graphics context."""

import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import time


TESTS = Path(__file__).resolve().parent
ROOT = TESTS.parents[1]
DEFAULT_SUITES = ["maintenance", "commands", "model", "astronomy", "j2k", "timelines", "event"]
SCRIPTS = {
    "j2k": TESTS / "j2k/run_j2k_tests.py",
    "timelines": TESTS / "timelines/run_timelines_tests.py",
    "event": TESTS / "event/run_event_tests.py",
    "shaders": TESTS / "opengl/validate_glsl_syntax.py",
    "wcs": TESTS / "wcs/run_jhv_wcs_hpc_validation_suite.py",
}
JAVA_TESTS = {
    "uri": ["source.FITSReaderTest", "layers.FITSSeriesTest"],
    "commands": ["io.samp.CommandStateTest", "io.TimeParserTest", "layers.ViewpointBehaviorTest", "display.DisplayLayoutTest", "thread.UiTimerTest", "time.CalendarModelTest"],
    "sidebar": ["layers.selector.SidebarTest", "layers.swek.swing.SWEKIconTest", "io.DataSourcesTest", "opengl.WindowsCanvasTest", "opengl.TimelineCanvasTest"],
    "astronomy": ["astronomy.PositionResponseTest", "astronomy.PositionLoadTest", "astronomy.SpiceTest", "astronomy.StarsTest", "layers.viewpoint.LocationProjectionTest", "layers.viewpoint.ViewpointOrbitTrailTest"],
    "model": ["io.ModelDataUriTest", "layers.connect.SunJSONTest", "opengl.model.AssimpMetaDataTest", "opengl.model.AssimpModelLoaderTest"],
    "opengl": ["opengl.EclipseRenderingTest", "opengl.ViewpointObjectNamesTest", "opengl.ColoredVertexRenderingTest", "opengl.ModelRenderingTest", "opengl.GLGrabRenderingTest", "opengl.TimelineRenderingTest", "movie.MovieCaptureTest", "opengl.GridRenderingTest", "opengl.SdfTextRenderingTest", "opengl.ImageRenderingTest", "opengl.AnnotationRenderingTest", "opengl.ContextRecoveryTest"],
}


def stage_tree(source, target):
    for path in source.rglob("*"):
        if not path.is_file():
            continue
        dest = target / path.relative_to(source)
        dest.parent.mkdir(parents=True, exist_ok=True)
        if dest.exists() or dest.is_symlink():
            dest.unlink()
        try:
            dest.symlink_to(path)
        except OSError:
            shutil.copy2(path, dest)


def run_java_suite(suite, native_resources=None, render_output=None, *, candidate_only=False):
    native_resources = native_resources.resolve() if native_resources else None
    render_output = render_output.resolve() if render_output else None
    if native_resources and not (native_resources / "jhv").is_dir():
        raise FileNotFoundError(native_resources / "jhv")
    if not native_resources and not (ROOT / "lib/jhv").is_dir():
        raise FileNotFoundError(ROOT / "lib/jhv")
    jars = sorted((ROOT / "lib").rglob("*.jar"))
    with tempfile.TemporaryDirectory(prefix="jhv-" + suite + "-tests-") as temporary:
        if native_resources:
            staged = Path(temporary) / "native-resources"
            staged_jhv = staged / "jhv"
            if candidate_only:
                stage_tree(native_resources / "jhv", staged_jhv)
                if (ROOT / "lib/jhv").is_dir():
                    for entry in (ROOT / "lib/jhv").iterdir():
                        if entry.is_dir() and not entry.name.startswith(("linux-", "macos-", "windows-")) and not (staged_jhv / entry.name).exists():
                            stage_tree(entry, staged_jhv / entry.name)
                directories = [staged]
                compile_options = ["--release", "25", "-encoding", "UTF-8", "-sourcepath", str(ROOT / "src")]
            else:
                stage_tree(ROOT / "lib/jhv", staged_jhv)
                stage_tree(native_resources / "jhv", staged_jhv)
                directories = [ROOT / "bin", staged, ROOT / "lib"]
                compile_options = []
        else:
            directories = [ROOT / "bin", ROOT / "lib"]
            compile_options = []
        classpath = os.pathsep.join(map(str, [*directories, *jars]))
        sources = [TESTS / suite / (name.rsplit(".", 1)[-1] + ".java") for name in JAVA_TESTS[suite]]
        subprocess.run(["javac", *compile_options, "-cp", classpath, "-d", temporary, *map(str, sources)],
                       cwd=ROOT, check=True, timeout=60)
        for name in JAVA_TESTS[suite]:
            home = Path(temporary) / name
            home.mkdir()
            print("Running " + name, flush=True)
            output_args = []
            if render_output and name in ("opengl.ColoredVertexRenderingTest", "opengl.ModelRenderingTest", "opengl.GridRenderingTest", "opengl.ImageRenderingTest", "opengl.ViewpointObjectNamesTest"):
                render_output.mkdir(parents=True, exist_ok=True)
                filename = name.rsplit(".", 1)[1]
                output_args = [str(render_output / (filename if filename in ("GridRenderingTest", "ImageRenderingTest", "ViewpointObjectNamesTest") else filename + ".png"))]
            subprocess.run([
                "java", "--enable-native-access=ALL-UNNAMED", "-Djava.awt.headless=" + str(suite != "sidebar").lower(),
                *(["--add-exports=java.desktop/sun.awt=ALL-UNNAMED", "--add-exports=java.desktop/sun.swing=ALL-UNNAMED"] if suite == "sidebar" else []),
                "-Duser.timezone=UTC", "-Duser.language=en", "-Duser.country=US", "-Duser.home=" + str(home),
                "-cp", os.pathsep.join([temporary, classpath]), "org.helioviewer.jhv." + name, *output_args,
            ], cwd=ROOT, check=True, timeout=120)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("suites", nargs="*", choices=[*DEFAULT_SUITES, "sidebar", "shaders", "wcs", "opengl", "uri"],
                        default=DEFAULT_SUITES, help="suites to run (default: %(default)s)")
    parser.add_argument("--no-build", action="store_true", help="skip the initial ant compile")
    parser.add_argument("--native-resources", type=Path, help="use a staged resource directory containing jhv/<platform>")
    parser.add_argument("--candidate-only", action="store_true", help="compile Java suites from source using only staged natives")
    parser.add_argument("--render-output", type=Path, help="save OpenGL regression images")
    args = parser.parse_args()
    if args.candidate_only and (not args.native_resources or not set(args.suites) <= JAVA_TESTS.keys()):
        parser.error("--candidate-only requires --native-resources and Java suites")
    if not args.no_build and not args.candidate_only and any(suite != "maintenance" and suite != "shaders" for suite in args.suites):
        subprocess.run(["ant", "compile"], cwd=ROOT, check=True)
    failed = []
    for suite in dict.fromkeys(args.suites):
        print("\nRunning suite: " + suite, flush=True)
        start = time.monotonic()
        try:
            if suite in JAVA_TESTS:
                run_java_suite(suite, args.native_resources, args.render_output, candidate_only=args.candidate_only)
            elif suite == "maintenance":
                for directory in (ROOT / "extra/licenses", ROOT / "extra/ffmpeg"):
                    subprocess.run([sys.executable, "-m", "unittest", "discover", "-s", str(directory), "-v"],
                                   cwd=ROOT, check=True, timeout=120)
            else:
                subprocess.run([sys.executable, str(SCRIPTS[suite])], cwd=ROOT, check=True)
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired, OSError) as error:
            detail = "exit status " + str(error.returncode) if isinstance(error, subprocess.CalledProcessError) else str(error)
            print("FAIL: " + suite + ": " + detail, flush=True)
            failed.append(suite)
        else:
            print(f"PASS: {suite} ({time.monotonic() - start:.1f}s)", flush=True)
    if failed:
        print("\nFailed suites: " + ", ".join(failed), flush=True)
        return 1
    print("\nAll requested suites passed.", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
