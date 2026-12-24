#!/usr/bin/env python3
"""Check JPIP retrieval and JPEG 2000 decoding against real data, after ant compile (JDK 25).

--live retrieves and decodes a fixed ROB AIA image, a movie and a Callisto spectrogram.
The offline tests are in the j2k suite of run_tests.py.
"""

import argparse
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
from urllib.request import urlopen

from check_native_build import bridge_resource

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from harness import JavaTests, ROOT
from run_tests import j2k_sources, stage_tree


parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--live", action="store_true", help="test live ROB retrieval (requires network and the native libraries)")
parser.add_argument("--callisto", type=Path, help="check crops offline against a local Callisto day")
parser.add_argument("--cleaner", action="store_true", help="with --live, also exercise GC-dependent abandoned-view cleanup")
parser.add_argument("--bridge", help="bridge library to use instead of the one in lib/jhv")
args = parser.parse_args()
if not args.live and not args.callisto:
    parser.error("use --live or --callisto; the offline tests run with extra/test/run_tests.py j2k")
if args.cleaner and not args.live:
    parser.error("--cleaner requires --live")

with tempfile.TemporaryDirectory(prefix="jhv-jpip-tests-") as temporary:
    work = Path(temporary)
    resources = None
    if args.bridge:
        resources = work / "resources"
        stage_tree(ROOT / "lib/jhv", resources / "jhv")
        target = resources / bridge_resource()
        target.unlink(missing_ok=True)
        shutil.copyfile(args.bridge, target)
    java = JavaTests(work)
    java.compile(j2k_sources())

    def run(name, *arguments, options=(), timeout):
        print("Running " + name, flush=True)
        job = java.job("j2k", name, *arguments, home="live", options=["-Xmx512m", *options], resources=resources)
        subprocess.run(job.command, cwd=ROOT, check=True, timeout=timeout)

    if args.callisto:
        run("timelines.radio.CallistoTest", args.callisto.resolve(), "--crops-only", timeout=180)
    if args.live:
        uri = "jpip://jpip.swhv.oma.be/aia_171/2026/09/09/2026_09_09__12_00_33_349__SDO_AIA_AIA_171.jp2"
        movie_request = ("https://api.swhv.oma.be/hv_docpage/v2/getJPX/?sourceId=10"
                         "&startTime=2026-09-08T12:00:00Z&endTime=2026-09-10T12:00:00Z"
                         "&cadence=1800&verbose=true&linked=true&jpip=true")
        print("Preparing movie through " + movie_request, flush=True)
        with urlopen(movie_request, timeout=180) as response:
            movie = json.load(response)["uri"]
        run("source.J2KReaderTest", uri, movie, timeout=360)
        callisto = "https://api.swhv.oma.be/hv_docpage/v2/getJP2Image/?sourceId=5000&date=2026-09-09T00:00:00Z"
        print("Retrieving " + callisto, flush=True)
        with urlopen(callisto, timeout=60) as response:
            (work / "callisto.jp2").write_bytes(response.read())
        run("layers.FrameDecoderTest", movie, uri, work / "callisto.jp2", timeout=510,
            options=["-Djhv.test.timeoutSeconds=480", "-Djhv.test.cleaner=" + str(args.cleaner).lower()])
        run("timelines.radio.CallistoTest", work / "callisto.jp2", timeout=180)
