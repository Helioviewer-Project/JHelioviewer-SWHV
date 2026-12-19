#!/usr/bin/env python3
"""Build the pinned FITS reader with CMake and the JPIP platform toolchains."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess
import tarfile

ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).resolve().parent
PLATFORMS = {
    "macos-arm64": ("macos-arm64", "libjhvfits.dylib"),
    "macos-x64": ("macos-amd64", "libjhvfits.dylib"),
    "linux-x64": ("linux-amd64", "libjhvfits.so"),
    "linux-arm64": ("linux-arm64", "libjhvfits.so"),
    "windows-x64": ("windows-amd64", "jhvfits.dll"),
    "windows-arm64": ("windows-arm64", "jhvfits.dll"),
}


def output(*command):
    return subprocess.check_output(command, text=True).strip()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", choices=PLATFORMS)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--install", action="store_true")
    args = parser.parse_args()
    destination = args.output.resolve()
    resource, name = PLATFORMS[args.target]
    build = destination / (args.target + "-build")
    manifest = json.loads((HERE / "cfitsio.json").read_text())
    options = []
    c_flags = ["-ffp-contract=off"]
    zlib_options = ["-DZLIB_BUILD_TESTING=OFF", "-DZLIB_BUILD_SHARED=OFF", "-DZLIB_BUILD_STATIC=ON"]
    cfitsio_options = []
    if args.target.startswith("macos"):
        if platform.system() != "Darwin":
            parser.error("macOS builds require macOS")
        architecture = "arm64" if args.target == "macos-arm64" else "x86_64"
        options = ["-DCMAKE_OSX_ARCHITECTURES=" + architecture, "-DCMAKE_OSX_DEPLOYMENT_TARGET=13.0"]
    elif args.target.startswith("linux-"):
        machines = ("x86_64", "amd64") if args.target == "linux-x64" else ("aarch64", "arm64")
        if platform.system() != "Linux" or platform.machine().lower() not in machines:
            parser.error(f"{args.target} builds require a matching Linux host")
    else:
        if platform.system() != "Windows":
            parser.error("Windows builds require Windows")
        if not os.environ.get("LLVM_MINGW_ROOT"):
            parser.error("Set LLVM_MINGW_ROOT to an unpacked LLVM-MinGW UCRT toolchain")
        tools = Path(os.environ["LLVM_MINGW_ROOT"]).resolve() / "bin"
        processor = "aarch64" if args.target == "windows-arm64" else "x86_64"
        machine = "ARM64" if args.target == "windows-arm64" else "AMD64"
        triplet = f"{processor}-w64-mingw32"
        options = ["-G", "Ninja", "-DCMAKE_SYSTEM_NAME=Windows", "-DCMAKE_SYSTEM_PROCESSOR=" + processor,
                   "-DCMAKE_C_COMPILER=" + (tools / f"{triplet}-clang.exe").as_posix()]
        # Keep source locations in CFITSIO error messages independent of the build path.
        c_flags.extend([f'-ffile-prefix-map="{ROOT.as_posix()}=."', f'-ffile-prefix-map="{build.as_posix()}=."'])
        zlib_options.append("-DCMAKE_RC_COMPILER=" + (tools / f"{triplet}-windres.exe").as_posix())
        cfitsio_options.append("-DCMAKE_CXX_COMPILER=" + (tools / f"{triplet}-clang++.exe").as_posix())
    commands = []

    def configure(source, folder, extra):
        command = ["cmake", "-S", str(source), "-B", str(folder), "-DCMAKE_BUILD_TYPE=Release",
                   "-DCMAKE_POSITION_INDEPENDENT_CODE=ON", "-DCMAKE_C_VISIBILITY_PRESET=hidden",
                   "-DCMAKE_C_FLAGS=" + " ".join(c_flags),
                   *options, *extra]
        commands.append(command)
        subprocess.run(command, check=True)

    def compile_and_install(folder):
        for command in (["cmake", "--build", str(folder), "--parallel", os.environ.get("CMAKE_BUILD_PARALLEL_LEVEL", "8")],
                        ["cmake", "--install", str(folder)]):
            commands.append(command)
            subprocess.run(command, check=True)

    for key in ("cfitsio", "zlib"):
        dependency = manifest[key]
        archive = HERE / f"{key}-{dependency['version']}.tar.xz"
        if hashlib.sha256(archive.read_bytes()).hexdigest() != dependency["archive_sha256"]:
            raise RuntimeError(f"{key} source checksum mismatch")
        source = build / (key + "-source")
        source.mkdir(parents=True, exist_ok=True)
        with tarfile.open(archive) as bundle:
            bundle.extractall(source, filter="data")
    zlib_prefix = build / "zlib-install"
    configure(build / "zlib-source", build / "zlib", [*zlib_options, "-DCMAKE_INSTALL_PREFIX=" + str(zlib_prefix)])
    compile_and_install(build / "zlib")
    cfitsio_prefix = build / "cfitsio-install"
    configure(build / "cfitsio-source", build / "cfitsio", [
        "-DBUILD_SHARED_LIBS=OFF", "-DUSE_CURL=OFF", "-DUSE_PTHREADS=ON",
        "-DTESTS=OFF", "-DITERPROGS=OFF", "-DUTILS=OFF",
        "-DZLIB_USE_STATIC_LIBS=ON", "-DZLIB_ROOT=" + str(zlib_prefix),
        "-DCMAKE_INSTALL_PREFIX=" + str(cfitsio_prefix), "-DCMAKE_INSTALL_LIBDIR=lib", *cfitsio_options])
    compile_and_install(build / "cfitsio")
    configure(ROOT / "native/fits", build / "adapter", ["-DCMAKE_PREFIX_PATH=" + str(cfitsio_prefix)])
    command = ["cmake", "--build", str(build / "adapter"), "--target", "jhvfits", "--parallel",
               os.environ.get("CMAKE_BUILD_PARALLEL_LEVEL", "8")]
    commands.append(command)
    subprocess.run(command, check=True)
    library = build / "adapter" / name
    expected_exports = {"jhv_fits_init", "jhv_fits_read_float", "jhv_fits_read_mask"}
    if args.target.startswith("macos"):
        if output("lipo", "-archs", str(library)) != architecture:
            raise ValueError("Unexpected macOS reader architecture")
        headers = output("otool", "-l", str(library))
        if not re.search(r"\bminos\s+13\.0\b", headers):
            raise ValueError("Reader must target macOS 13.0")
        if not re.search(r"\bnlocalsym\s+0\b", headers):
            raise ValueError("macOS release reader must be stripped")
        if re.search(r"lib(?:cfitsio|z)\.", output("otool", "-L", str(library))):
            raise ValueError("CFITSIO and zlib must be linked statically")
        exports = {line.removeprefix("_") for line in output("nm", "-gUj", str(library)).splitlines() if line}
        if exports != expected_exports:
            raise ValueError(f"Unexpected macOS reader exports: {sorted(exports ^ expected_exports)}")
    elif args.target.startswith("linux-"):
        architecture = "x86-64" if args.target == "linux-x64" else "aarch64"
        if not re.search(rf"ELF 64-bit.*{architecture}", output("file", str(library))):
            raise ValueError(f"Reader architecture does not match {args.target}")
        versions = re.findall(r"\bGLIBC_(\d+)\.(\d+)(?:\.(\d+))?", output("readelf", "--version-info", str(library)))
        if any(tuple(int(v or 0) for v in version) > (2, 17, 0) for version in versions):
            raise ValueError("Reader requires a glibc newer than 2.17; use the JPIP manylinux2014 image")
        if re.search(r"lib(?:cfitsio|z|stdc\+\+|gcc_s)\.", output("readelf", "-d", str(library))):
            raise ValueError("Unexpected dynamic dependency")
        if ".symtab" in output("readelf", "-SW", str(library)):
            raise ValueError("Linux release reader must be stripped")
        exports = {line.split()[0] for line in output("nm", "-D", "--defined-only", "-P", str(library)).splitlines() if line}
        if exports != expected_exports:
            raise ValueError(f"Unexpected Linux reader exports: {sorted(exports ^ expected_exports)}")
    else:
        subprocess.run([str(tools / "llvm-strip.exe"), "--strip-unneeded", "--preserve-dates", str(library)], check=True)
        headers = output(str(tools / "llvm-readobj.exe"), "--file-headers", "--coff-imports", str(library))
        if (not re.search(rf"\bMachine: IMAGE_FILE_MACHINE_{machine}\b", headers)
                or not re.search(r"MajorSubsystemVersion:\s+5\b", headers)
                or not re.search(r"MinorSubsystemVersion:\s+2\b", headers)):
            raise ValueError(f"Reader must be a {args.target} DLL with subsystem version 5.2")
        if re.search(r"(?im)^\s*Name: (?:cfitsio|zlib|libgcc|libstdc\+\+|libwinpthread|libc\+\+|libunwind|MSVCP|VCRUNTIME).*\.dll$", headers):
            raise ValueError("Unexpected Windows runtime dependency")
    installed = destination / resource / name
    installed.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(library, installed)
    cache = (build / "adapter/CMakeCache.txt").read_text()
    compiler = re.search(r"^CMAKE_C_COMPILER:[^=]+=(.+)$", cache, re.MULTILINE).group(1)
    record = {"platform": args.target, "source": manifest, "commands": commands,
              "cmake": output("cmake", "--version").splitlines()[0],
              "compiler": output(compiler, "--version").splitlines()[0],
              "bytes": installed.stat().st_size, "sha256": hashlib.sha256(installed.read_bytes()).hexdigest()}
    (destination / "builds.json").write_text(json.dumps([record], indent=2) + "\n")
    if args.install:
        target = ROOT / "lib/jhv" / resource / name
        staged = target.with_suffix(target.suffix + ".new")
        shutil.copy2(installed, staged)
        staged.replace(target)
    print(f"Built {args.target}: {installed}", flush=True)


if __name__ == "__main__":
    main()
