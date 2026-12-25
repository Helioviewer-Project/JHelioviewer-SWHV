#!/usr/bin/env python3
"""Run JHV regression suites, several tests at a time. Defaults to those needing no display, network, Electron or Python packages."""

import argparse
import gzip
import json
from pathlib import Path
import platform
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile

from harness import DEFAULT_JOBS, Job, JavaTests, ROOT, TESTS, run_jobs, test_environment
import jacoco


# Tests that take the longest first, so that none is left running alone at the end.
DEFAULT_SUITES = ["app", "opengl", "event", "j2k", "commands", "astronomy", "timelines", "loading", "uri", "model", "wcs", "maintenance"]
# Suites whose tests need nothing but their own home. The others are listed in the functions below.
JAVA_TESTS = {
    "app": ["app.ApplicationTest"],
    "uri": ["source.FITSReaderTest", "layers.FITSSeriesTest"],
    "commands": ["io.samp.CommandStateTest", "io.TimeParserTest", "layers.ViewpointBehaviorTest", "thread.UiTimerTest", "time.CalendarModelTest"],
    "sidebar": ["layers.selector.SidebarTest", "layers.swek.swing.SWEKIconTest", "io.DataSourcesTest", "opengl.WindowsCanvasTest", "opengl.TimelineCanvasTest"],
    "astronomy": ["astronomy.PositionResponseTest", "astronomy.PositionLoadTest", "astronomy.SpiceTest", "astronomy.StarsTest", "layers.viewpoint.LocationProjectionTest", "layers.viewpoint.ViewpointOrbitTrailTest"],
    "model": ["layers.connect.SunJSONTest", "opengl.model.AssimpModelLoaderTest"],
    "timelines": ["timelines.band.TimelineDataTest", "timelines.band.HapiCatalogTest", "timelines.band.BandReaderCdfTest", "timelines.image.ImageSliceTest"],
    "loading": ["io.samp.SampLoadTest", "io.catalog.CatalogTest", "layers.pfss.PfssTest"],
    "wcs": ["metadata.WcsInterpreterTest", "wcs.WcsLibraryTest"],
    "opengl": ["opengl.ImageRenderingTest", "opengl.EclipseRenderingTest", "opengl.ViewpointObjectNamesTest", "opengl.ColoredVertexRenderingTest", "opengl.ModelRenderingTest", "opengl.GLGrabRenderingTest", "opengl.TimelineRenderingTest", "movie.MovieCaptureTest", "layers.RecordingTest", "opengl.GridRenderingTest", "opengl.SdfTextRenderingTest", "opengl.AnnotationRenderingTest", "opengl.ContextRecoveryTest"],
}
MAG_CDF = TESTS / "data/solo_L2_mag-rtn-normal-1-minute_20201006_V03.cdf"
ARGUMENTS = {
    "metadata.WcsInterpreterTest": [TESTS / "data/lasco_c3_legacy.xml"],
    "timelines.band.BandReaderCdfTest": [MAG_CDF, TESTS / "data/solo_L2_swa-pas-grnd-mom_20240429_V02.cdf"],
    "io.samp.SampLoadTest": [MAG_CDF, TESTS / "data/sample.171.fits"],
}
# Tests that save their images with --render-output: a folder, or one PNG.
RENDER_FOLDERS = ("opengl.GridRenderingTest", "opengl.ImageRenderingTest", "opengl.ViewpointObjectNamesTest")
RENDER_FILES = ("opengl.ColoredVertexRenderingTest", "opengl.ModelRenderingTest")
SCRIPTS = {
    "shaders": [TESTS / "opengl/validate_glsl_syntax.py"],
    "fragments": [TESTS / "wcs/test_wcs_rendering.py", "--backend", "default"],
    "wcs-metadata": [TESTS / "wcs/compare_java_metadata_to_validator.py"],
    "wcs-reference": [TESTS / "wcs/run_jhv_wcs_hpc_validation_suite.py", "--keep-going", "--jobs", str(DEFAULT_JOBS)],
}


def java_jobs(java, suite, render_output):
    jobs = []
    for name in JAVA_TESTS[suite]:
        arguments = ARGUMENTS.get(name, [])
        if render_output and name in RENDER_FOLDERS + RENDER_FILES:
            render_output.mkdir(parents=True, exist_ok=True)
            arguments = [render_output / (name.rsplit(".", 1)[1] + (".png" if name in RENDER_FILES else ""))]
        if suite == "sidebar":  # Real windows compete for the focus, one at a time.
            jobs.append(java.job(suite, name, *arguments, headless=False, after=jobs[-1].name if jobs else None,
                                 options=["--add-exports=java.desktop/sun.awt=ALL-UNNAMED", "--add-exports=java.desktop/sun.swing=ALL-UNNAMED"]))
        else:
            jobs.append(java.job(suite, name, *arguments))
    return jobs


def j2k_sources():
    # The live tests are compiled too, so that API changes cannot silently break them.
    return [*(path for path in (TESTS / "j2k").glob("*.java") if path.name not in ("J2KNativeTest.java", "KakaduReference.java")),
            TESTS / "timelines/ReferenceChart.java", TESTS / "uri/FramesLoadTest.java", TESTS / "uri/LayerLoadTest.java"]


def j2k_jobs(java):
    def job(name, *args, **settings):
        return java.job("j2k", name, *args, **settings)

    leaks = ["-da", "-Dorg.lwjgl.util.DebugAllocator=true"]
    small = ["-Xmx64m"]
    fits = java.work / "fits"
    fits.mkdir()
    inputs = []
    for name in ("psp_L3_wispr_20231227T150508_V1_1211.fits", "psp_L3_wispr_20231227T150704_V1_2222.fits", "solo_L2_eui-fsi174-image_20251002T150055171_V00.fits"):
        inputs.append(shutil.copyfile(TESTS / "data" / name, fits / name))
    bogus = fits / "not-an-image.txt"
    bogus.write_text("Not an image\n")
    archive = java.work / "two.zip"
    with zipfile.ZipFile(archive, "w") as zip_file:
        for path in inputs[:2]:
            zip_file.write(path, path.name)
            zip_file.writestr("__MACOSX/._" + path.name, "The attributes of the file on macOS\n")
    (fits / ".DS_Store").write_text("The view of the folder on macOS\n")

    jobs = [
        job("source.jpip.JPIPSocketTest", options=small),
        job("source.jpip.HTTPStreamTest", options=small),
        job("source.jpip.JPIPCacheManagerTest", options=small),
        job("layers.FramesLoadTest", *inputs, archive, bogus),
        job("layers.LayerLoadTest", inputs[0], bogus),
        job("layers.FramesTest", options=["-Dorg.lwjgl.util.DebugAllocator=true"]),
        job("image.ImageBufferCacheTest", options=leaks),
        job("image.RasterSourceTest", options=leaks),
        # Two processors, so that each thread filters several column blocks on any machine
        job("image.FilterMGNTest", options=["-XX:ActiveProcessorCount=2"]),
        job("image.FilterWOWTest"),
        job("time.TimeMapTest"),
        job("io.ImageRequestSettingsTest"),
        job("source.J2KReaderTest"),
        job("timelines.radio.SpectrogramTest", TESTS / "data/spectrogram.jp2"),
    ]
    if platform.system() != "Windows":
        jobs.append(job("source.jpip.JPIPCacheManagerTest", "--windows-path", label="JPIPCacheManagerTest with Windows paths", options=small))
    profiles = ["stored", "override", "partial", "missing", "wrong", "bypass", "failover"]
    for proxy, names in (("http", [*profiles, "hostname", "blocked", "mixed"]), ("socks", profiles)):
        jobs.extend(job("source.jpip.JPIPSocketTest", proxy, name, label=f"{proxy} proxy {name}", options=small) for name in names)
    return jobs


def event_jobs(java):
    fixture = java.work / "hek-events.json"
    fixture.write_bytes(gzip.decompress((TESTS / "event/hek-events.json.gz").read_bytes()))

    def job(name, *args, **settings):
        # Headless event layers must load their OpenGL icons without the Swing look and feel.
        return java.job("event", name, *args, without="flatlaf-", **settings)

    jobs = [
        job("event.sources.HEKHandlerTest", fixture),
        job("event.SWEKIntegrationTest", fixture),
        job("event.EventFilterRequestsTest"),
        job("event.EventRefreshTest"),
        job("layers.SWEKLayerTest"),
        *(job("event.EventCacheTest", scenario, label="EventCacheTest " + scenario) for scenario in ("groups", "downloads")),
        # reload reads the database that store has left.
        job("event.EventDatabaseTest", "store", label="EventDatabaseTest store", home="event-persistence"),
        job("event.EventDatabaseTest", "reload", label="EventDatabaseTest reload", home="event-persistence", after="EventDatabaseTest store"),
        *(job("event.EventDatabaseTest", scenario, label="EventDatabaseTest " + scenario)
          for scenario in ("parameters", "relations", "decoding", "schema-failure", "setup-failure")),
    ]
    for scenario in ("duplicate-supplier", "missing-definition", "disabled-source"):
        config = json.loads((ROOT / "lib/jhv/settings/SWEK.json").read_text())
        suppliers = config["events_types"][0]["suppliers"]
        if scenario == "duplicate-supplier":
            suppliers[1]["id"] = suppliers[0]["id"]
        elif scenario == "missing-definition":
            del config["sources"][0]["numeric_parameters"]["ar_noaanum"]
        else:
            suppliers[0]["source"] = "COMESEP"
        resources = java.work / scenario
        settings = resources / "jhv/settings"
        settings.mkdir(parents=True)
        (settings / "SWEK.json").write_text(json.dumps(config))
        jobs.append(job("event.SWEKIntegrationTest", "config-" + scenario, label="SWEKIntegrationTest " + scenario, resources=resources))
    return jobs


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


# Classpath directories and compiler options that use the staged native libraries.
def stage_natives(native_resources, staged, candidate_only):
    if not candidate_only:
        stage_tree(ROOT / "lib/jhv", staged / "jhv")
        stage_tree(native_resources / "jhv", staged / "jhv")
        return [ROOT / "bin", staged, ROOT / "lib"], []
    stage_tree(native_resources / "jhv", staged / "jhv")
    for entry in (ROOT / "lib/jhv").iterdir():
        if entry.is_dir() and not entry.name.startswith(("linux-", "macos-", "windows-")) and not (staged / "jhv" / entry.name).exists():
            stage_tree(entry, staged / "jhv" / entry.name)
    return [staged], ["--release", "25", "-encoding", "UTF-8", "-sourcepath", str(ROOT / "src")]


def suite_jobs(java, suites, render_output=None):
    sources, jobs = set(), []
    for suite in suites:
        if suite in JAVA_TESTS:
            sources.update(TESTS / suite / (name.rsplit(".", 1)[-1] + ".java") for name in JAVA_TESTS[suite])
            jobs.extend(java_jobs(java, suite, render_output))
        elif suite == "j2k":
            sources.update(j2k_sources())
            jobs.extend(j2k_jobs(java))
        elif suite == "event":
            sources.update((TESTS / "event").glob("*.java"))
            jobs.extend(event_jobs(java))
        elif suite == "maintenance":
            jobs.extend(Job(suite, name, [sys.executable, "-m", "unittest", "discover", "-s", str(ROOT / "extra" / name), "-v"])
                        for name in ("licenses", "ffmpeg"))
        else:
            jobs.append(Job(suite, Path(SCRIPTS[suite][0]).stem, [sys.executable, *map(str, SCRIPTS[suite])], timeout=600))
    if "timelines" in suites:
        sources.add(TESTS / "timelines/ReferenceChart.java")
    if sources:
        java.compile(sorted(sources))
    return jobs


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("suites", nargs="*", choices=[*DEFAULT_SUITES, "sidebar", "shaders", "fragments", "wcs-metadata", "wcs-reference"],
                        default=DEFAULT_SUITES, help="suites to run (default: %(default)s)")
    parser.add_argument("--no-build", action="store_true", help="skip the initial ant compile")
    parser.add_argument("--jobs", type=int, default=DEFAULT_JOBS, help="tests to run at a time (default: %(default)s)")
    parser.add_argument("--verbose", action="store_true", help="also print the output of tests that pass")
    parser.add_argument("--coverage", action="store_true", help="write a JaCoCo report of the Java code that the tests execute to tmp/coverage")
    parser.add_argument("--native-resources", type=Path, help="use a staged resource directory containing jhv/<platform>")
    parser.add_argument("--candidate-only", action="store_true", help="compile Java suites from source using only staged natives")
    parser.add_argument("--render-output", type=Path, help="save OpenGL regression images")
    args = parser.parse_args()
    if args.candidate_only and (not args.native_resources or not set(args.suites) <= JAVA_TESTS.keys()):
        parser.error("--candidate-only requires --native-resources and suites among " + ", ".join(JAVA_TESTS))
    if args.native_resources and not (args.native_resources / "jhv").is_dir():
        parser.error(f"{args.native_resources / 'jhv'} is not a directory")
    suites = list(dict.fromkeys(args.suites))
    if not args.no_build and not args.candidate_only and not set(suites) <= {"maintenance", "shaders"}:
        subprocess.run(["ant", "compile", "version"], cwd=ROOT, check=True)

    start = time.monotonic()
    with tempfile.TemporaryDirectory(prefix="jhv-tests-") as temporary:
        settings = stage_natives(args.native_resources.resolve(), Path(temporary) / "native-resources", args.candidate_only) if args.native_resources else ()
        java = JavaTests(temporary, *settings)
        jobs = suite_jobs(java, suites, args.render_output.resolve() if args.render_output else None)
        env = test_environment()
        if args.coverage:
            record = Path(temporary) / "jacoco.exec"
            env = jacoco.environment(env, record)
        failed = run_jobs(jobs, env, args.jobs, args.verbose)
        if args.coverage:
            print("\n" + jacoco.summary(record, ROOT / "tmp/coverage"), flush=True)
    seconds = time.monotonic() - start
    if failed:
        print(f"\n{len(failed)} of {len(jobs)} tests failed in {seconds:.1f}s: " + ", ".join(job.suite + ": " + job.name for job in failed), flush=True)
        return 1
    print(f"\nAll {len(jobs)} tests passed in {seconds:.1f}s.", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
