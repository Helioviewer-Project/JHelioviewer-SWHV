#!/usr/bin/env python3
"""Package the C sources JHV needs from NAIF's N0067 archives."""

import argparse
import hashlib
import io
from pathlib import Path, PurePosixPath
import subprocess
import tarfile
import tempfile
import zipfile

from build import manifest

SOURCE_DIRS = {"include", "src/cspice", "src/csupport", "src/tutils_c", "src/JNISpice"}


def selected(path):
    return (len(path.parts) > 2 and "/".join(path.parts[1:-1]) in SOURCE_DIRS
            and path.suffix in (".c", ".h") and path.name not in ("jni.h", "jni_md.h"))


def read_sources(path, expected):
    if hashlib.sha256(path.read_bytes()).hexdigest() != expected:
        raise ValueError(f"Upstream checksum mismatch for {path.name}")
    if path.suffix == ".zip":
        with zipfile.ZipFile(path) as archive:
            return {str(PurePosixPath(name).relative_to("JNISpice")): archive.read(name).replace(b"\r\n", b"\n")
                    for name in archive.namelist() if selected(PurePosixPath(name))}
    with tempfile.TemporaryFile() as uncompressed:
        subprocess.run(["gzip", "-dc", str(path.resolve())], stdout=uncompressed, check=True)
        uncompressed.seek(0)
        with tarfile.open(fileobj=uncompressed, mode="r:") as archive:
            sources = {}
            for entry in archive:
                name = PurePosixPath(entry.name)
                if entry.isfile() and selected(name):
                    sources["/".join(name.parts[1:])] = archive.extractfile(entry).read()
            return sources


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archives", type=Path, help="directory containing the four archives named in jnispice.json")
    parser.add_argument("output", type=Path, help="output .tar.xz path")
    args = parser.parse_args()
    sources = {os: read_sources(args.archives / spec["file"], spec["sha256"])
               for os, spec in manifest()["upstream"].items()}
    linux = sources["linux"]
    macos_x64 = sources["macos-x64"]
    macos_arm64 = macos_x64 | sources["macos-arm64"]
    # The ARM64 C toolkit has no JNI test utilities. Use its platform header there too.
    macos_arm64["src/tutils_c/SpiceZpl.h"] = macos_arm64["include/SpiceZpl.h"]
    bundle = {f"JNISpice/{path}": data for path, data in linux.items()}
    for target, variant in (("macos-x64", macos_x64), ("macos-arm64", macos_arm64),
                            ("windows-x64", sources["windows-x64"])):
        if variant.keys() != linux.keys():
            raise ValueError(f"The source file list differs for {target}")
        bundle.update({f"overrides/{target}/{path}": data for path, data in variant.items() if linux[path] != data})
    with tarfile.open(args.output, "w:xz") as output:
        for path, data in sorted(bundle.items()):
            member = tarfile.TarInfo(path)
            member.size = len(data)
            member.mode = 0o644
            output.addfile(member, io.BytesIO(data))
    print(hashlib.sha256(args.output.read_bytes()).hexdigest())


if __name__ == "__main__":
    main()
