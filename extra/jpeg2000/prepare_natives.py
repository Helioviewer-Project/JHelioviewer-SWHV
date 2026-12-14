#!/usr/bin/env python3
"""Stage verified OpenJPEG bridges without replacing installed files."""

import argparse
import hashlib
from pathlib import Path
import re

from build_openjpeg import PLATFORMS, ROOT


def prepare(builds, output, platforms):
    # Verify the entire selection before writing any files.
    files = {}
    for platform in platforms:
        resource, name = PLATFORMS[platform]
        build = builds / platform
        info = (build / "build-info.txt").read_bytes()
        data = (build / name).read_bytes()
        lines = info.decode("utf-8-sig").splitlines()
        hashes = [line for line in lines if re.match(r"[0-9a-f]{64}  ", line)]
        if hashes != [f"{hashlib.sha256(data).hexdigest()}  {name}"]:
            raise ValueError(f"expected only the verified OpenJPEG bridge in {build / 'build-info.txt'}")

        candidate = output / "jhv" / resource / name
        if candidate.resolve() == (ROOT / "lib/jhv" / resource / name).resolve():
            raise ValueError("output must be a staging directory outside lib")
        files[candidate] = data
        files[output / f"{platform}-openjpeg-build-info.txt"] = info

    for path, data in files.items():
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
        print(f"Prepared {path}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("builds", type=Path, help="parent of the platform build directories")
    parser.add_argument("output", type=Path, help="directory for staged libraries and build records")
    parser.add_argument("--platform", choices=PLATFORMS, action="append", help="stage only this platform (repeatable)")
    args = parser.parse_args()
    try:
        prepare(args.builds, args.output, args.platform or PLATFORMS)
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
