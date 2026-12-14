#!/usr/bin/env python3
"""Stage OpenJPEG bridges without replacing installed files."""

import argparse
import hashlib
from pathlib import Path
import re


PLATFORMS = {
    "macos-arm64": ("macos-arm64", "libjhvj2k_opj.dylib"),
    "macos-x64": ("macos-amd64", "libjhvj2k_opj.dylib"),
    "linux-x64": ("linux-amd64", "libjhvj2k_opj.so"),
    "linux-arm64": ("linux-arm64", "libjhvj2k_opj.so"),
    "windows-x64": ("windows-amd64", "jhvj2k_opj.dll"),
    "windows-arm64": ("windows-arm64", "jhvj2k_opj.dll"),
}


def prepare(root, builds, output, platform):
    resource, name = PLATFORMS[platform]
    build = builds / platform
    info = (build / "build-info.txt").read_text(encoding="utf-8-sig")
    data = (build / name).read_bytes()
    if re.findall(r"^([0-9a-f]{64})  (.+)$", info, re.MULTILINE) != [(hashlib.sha256(data).hexdigest(), name)]:
        raise ValueError(f"expected only the verified OpenJPEG bridge in {build / 'build-info.txt'}")

    candidate = output / "jhv" / resource
    if candidate.resolve() == (root / "lib/jhv" / resource).resolve():
        raise ValueError("output must be a staging directory outside lib")
    candidate.mkdir(parents=True, exist_ok=True)
    (candidate / name).write_bytes(data)
    (output / f"{platform}-openjpeg-build-info.txt").write_text(info, encoding="utf-8")
    print(f"Prepared {candidate}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("builds", type=Path, help="parent of the platform build directories")
    parser.add_argument("output", type=Path, help="directory for staged libraries and build records")
    parser.add_argument("--platform", choices=PLATFORMS, action="append", help="stage only this platform (repeatable)")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    if any("kdu" in f.name.lower() or "kakadu" in f.name.lower() for f in (args.output / "jhv").rglob("*")):
        parser.error("staging directory contains obsolete decoder files")
    args.output.mkdir(parents=True, exist_ok=True)
    for platform in args.platform or PLATFORMS:
        if (not args.platform and platform in ("linux-arm64", "windows-arm64")
                and not (args.builds / platform / "build-info.txt").is_file()):
            continue
        prepare(root, args.builds, args.output, platform)


if __name__ == "__main__":
    main()
