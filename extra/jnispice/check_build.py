#!/usr/bin/env python3
"""Validate and package a JNISpice candidate."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import shutil
import subprocess
import sys
import tempfile

from build import PLATFORMS, ROOT, check_library, manifest


def run(command, log):
    with log.open("wb") as output:
        result = subprocess.run(command, cwd=ROOT, stdout=output, stderr=subprocess.STDOUT, timeout=180)
    print(log.read_text(encoding="utf-8", errors="replace"), end="", flush=True)
    result.check_returncode()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="output directory from build.py")
    parser.add_argument("--platform", choices=PLATFORMS, required=True)
    args = parser.parse_args()
    target = args.platform
    resource, name = PLATFORMS[target]
    output = args.output.resolve()
    artifact = output / "artifacts" / target
    logs = output / "validation" / target
    for path in (artifact, logs):
        if path.exists():
            shutil.rmtree(path)
    logs.mkdir(parents=True)

    library = output / resource / name
    record, = json.loads((output / "builds.json").read_text())
    if record["platform"] != target or record["source"] != manifest():
        raise ValueError("Build record does not match the platform and pinned sources")
    if library.stat().st_size != record["bytes"] or hashlib.sha256(library.read_bytes()).hexdigest() != record["sha256"]:
        raise ValueError("JNISpice candidate does not match its build record")
    revision = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True).strip()
    dirty = bool(subprocess.check_output(["git", "status", "--porcelain"], cwd=ROOT, text=True).strip())
    on_actions = os.environ.get("GITHUB_ACTIONS") == "true"
    if on_actions and (revision.lower() != os.environ["JHV_COMMIT"].lower() or dirty):
        raise ValueError("CI validation requires a clean checkout of the requested commit")

    count = check_library(library, target)
    print(f"Validated {count} JNI exports and platform baseline for {target}", flush=True)
    run(["java", "-version"], logs / "java-version.log")
    with tempfile.TemporaryDirectory(prefix="jhv-jnispice-check-") as temporary:
        native_resources = Path(temporary)
        natives = native_resources / "jhv" / resource
        natives.mkdir(parents=True)
        shutil.copy2(library, natives / name)
        run([sys.executable, str(ROOT / "extra/test/run_tests.py"), "astronomy", "--candidate-only",
             "--native-resources", str(native_resources)], logs / "astronomy.log")

    artifact.mkdir(parents=True)
    shutil.copy2(library, artifact / name)
    shutil.copy2(ROOT / "resources/licenses/SPICE.txt", artifact / "SPICE.txt")
    (artifact / "builds.json").write_text(json.dumps([record], indent=2) + "\n")
    validation = {
        "status": "passed", "platform": target, "binary_sha256": record["sha256"],
        "source_revision": revision, "source_dirty": dirty, "tests": ["astronomy"],
        "host": {"system": platform.system(), "machine": platform.machine(), "release": platform.release()},
        "java_wrapper_sha256": hashlib.sha256((ROOT / "lib/jnispice.jar").read_bytes()).hexdigest(),
        "workflow_commit": os.environ.get("WORKFLOW_COMMIT"), "workflow_ref": os.environ.get("WORKFLOW_REF"),
        "run_url": (os.environ["GITHUB_SERVER_URL"] + "/" + os.environ["GITHUB_REPOSITORY"] + "/actions/runs/" + os.environ["GITHUB_RUN_ID"])
                   if on_actions else None,
    }
    (artifact / "validation.json").write_text(json.dumps(validation, indent=2) + "\n")
    for log in logs.iterdir():
        shutil.copy2(log, artifact / log.name)
    checksums = [hashlib.sha256(path.read_bytes()).hexdigest() + "  " + path.name for path in sorted(artifact.iterdir())]
    (artifact / "SHA256SUMS").write_text("\n".join(checksums) + "\n")
    print(f"Validated {target}: {artifact}", flush=True)


if __name__ == "__main__":
    main()
