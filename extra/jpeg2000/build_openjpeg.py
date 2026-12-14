#!/usr/bin/env python3
"""Build and record an OpenJPEG bridge for the current host platform."""

import argparse
import hashlib
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess


ROOT = Path(__file__).resolve().parents[2]
PLATFORMS = {
    "macos-arm64": ("macos-arm64", "libjhvj2k_opj.dylib"),
    "macos-x64": ("macos-amd64", "libjhvj2k_opj.dylib"),
    "linux-x64": ("linux-amd64", "libjhvj2k_opj.so"),
    "linux-arm64": ("linux-arm64", "libjhvj2k_opj.so"),
    "windows-x64": ("windows-amd64", "jhvj2k_opj.dll"),
    "windows-arm64": ("windows-arm64", "jhvj2k_opj.dll"),
}


def output(*command):
    return subprocess.check_output(command, text=True).strip()


def check_exports(exports):
    header = (ROOT / "native/jpeg2000/jhv_j2k.h").read_text()
    expected = set(re.findall(r"\b(jhv_j2k_\w+)\s*\(", header))
    if exports != expected:
        raise ValueError(f"bridge exports differ from jhv_j2k.h: {sorted(exports ^ expected)}")


def check_macos(library, architecture):
    if output("lipo", "-archs", library) != architecture:
        raise ValueError("unexpected macOS bridge architecture")
    if "kdu" in output("otool", "-L", library).lower().split("\n", 1)[-1]:
        raise ValueError("unexpected Kakadu dependency")
    headers = output("otool", "-l", library)
    if not re.search(r"\bminos\s+13\.0\b", headers):
        raise ValueError("bridge must target macOS 13.0")
    if not re.search(r"\bnlocalsym\s+0\b", headers):
        raise ValueError("macOS release bridge must be stripped")
    symbols = output("nm", "-gUj", library)
    check_exports({name.removeprefix("_") for name in symbols.splitlines()})


def check_linux(library, elf_architecture):
    if not re.search(r"ELF 64-bit.*" + elf_architecture, output("file", library)):
        raise ValueError(f"expected a 64-bit {elf_architecture} bridge")
    versions = re.findall(r"\bGLIBC_(\d+)\.(\d+)(?:\.(\d+))?", output("readelf", "--version-info", library))
    if any(tuple(int(value or 0) for value in version) > (2, 17, 0) for version in versions):
        raise ValueError("bridge requires a glibc newer than 2.17")
    dynamic = output("readelf", "-d", library)
    if "kdu" in dynamic.lower():
        raise ValueError("unexpected Kakadu dependency")
    if "libstdc++" in dynamic or "libgcc_s" in dynamic:
        raise ValueError("GNU runtimes must be linked statically")
    if ".symtab" in output("readelf", "-SW", library):
        raise ValueError("Linux release bridge must be stripped")
    symbols = output("nm", "-D", "--defined-only", "-P", library)
    check_exports({line.split()[0] for line in symbols.splitlines()})


def check_windows(library, machine, readobj):
    headers = output(readobj, "--file-headers", "--coff-imports", library)
    if (not re.search(rf"\bMachine: IMAGE_FILE_MACHINE_{machine}\b", headers)
            or not re.search(r"MajorSubsystemVersion:\s+5\b", headers)
            or not re.search(r"MinorSubsystemVersion:\s+2\b", headers)):
        raise ValueError(f"expected an {machine} DLL with subsystem version 5.2")
    if (not re.search(r"(?m)^\s*SymbolCount: 0$", headers)
            or not re.search(r"(?m)^\s*DebugRVA: 0x0$", headers)
            or not re.search(r"(?m)^\s*DebugSize: 0x0$", headers)):
        raise ValueError("bridge must be stripped at link time")
    if re.search(r"(?im)^\s*Name: (?:libgcc|libstdc\+\+|libwinpthread|libc\+\+|libunwind|kdu).*\.dll$", headers):
        raise ValueError("unexpected Windows runtime or Kakadu dependency")


def build_bridge(build, esajpip, *options):
    subprocess.run(["cmake", "-S", ROOT / "native/jpeg2000", "-B", build,
                    "-DCMAKE_BUILD_TYPE=Release", f"-DESAJPIP={esajpip}", *options], check=True)
    subprocess.run(["cmake", "--build", build, "--target", "jhvj2k", "--parallel",
                    os.environ.get("CMAKE_BUILD_PARALLEL_LEVEL", "8")], check=True)


def write_artifact(library, destination, esajpip):
    records = []
    for label, checkout in (("JHV", ROOT), ("esajpip", esajpip)):
        records.append(label + ": " + output("git", "-C", checkout, "rev-parse", "HEAD"))
        if output("git", "-C", checkout, "-c", "core.fsmonitor=false", "status", "--porcelain"):
            records.append("  working tree has local changes")
    records.append(output("cmake", "--version").splitlines()[0])
    cache = (library.parent / "CMakeCache.txt").read_text()
    compiler = re.search(r"^CMAKE_CXX_COMPILER:[^=]+=(.+)$", cache, re.MULTILINE).group(1)
    records.append(output(compiler, "--version").splitlines()[0])
    records.append(hashlib.sha256(library.read_bytes()).hexdigest() + "  " + library.name)
    destination.mkdir(parents=True, exist_ok=True)
    shutil.copy2(library, destination)
    (destination / "build-info.txt").write_text("\n".join(records) + "\n")
    print("Created " + str(destination / library.name))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", choices=PLATFORMS)
    parser.add_argument("--esajpip", type=Path, required=True, help="esajpip source checkout")
    parser.add_argument("--output", type=Path, required=True, help="parent of platform artifact directories")
    args = parser.parse_args()
    system, arch = args.target.split("-")
    host = {"macos": "Darwin", "linux": "Linux", "windows": "Windows"}[system]
    if platform.system() != host:
        parser.error(f"{args.target} builds require {host}")

    esajpip = args.esajpip.resolve()
    output_dir = args.output.resolve()
    build = output_dir / (args.target + "-build")
    _, name = PLATFORMS[args.target]
    library = build / name
    if system == "macos":
        architecture = "arm64" if arch == "arm64" else "x86_64"
        build_bridge(build, esajpip, f"-DCMAKE_OSX_ARCHITECTURES={architecture}")
        check_macos(library, architecture)
    elif system == "linux":
        machines = ("aarch64", "arm64") if arch == "arm64" else ("x86_64", "amd64")
        if platform.machine().lower() not in machines:
            parser.error(f"{args.target} builds require a matching Linux host")
        build_bridge(build, esajpip)
        check_linux(library, "ARM aarch64" if arch == "arm64" else "x86-64")
    else:
        if not os.environ.get("LLVM_MINGW_ROOT"):
            parser.error("Set LLVM_MINGW_ROOT to an unpacked LLVM-MinGW UCRT toolchain")
        tools = Path(os.environ["LLVM_MINGW_ROOT"]).resolve() / "bin"
        processor = "aarch64" if arch == "arm64" else "x86_64"
        triplet = f"{processor}-w64-mingw32"
        build_bridge(build, esajpip, "-G", "Ninja", "-DCMAKE_SYSTEM_NAME=Windows",
                     f"-DCMAKE_SYSTEM_PROCESSOR={processor}",
                     f"-DCMAKE_C_COMPILER={tools / triplet}-clang.exe",
                     f"-DCMAKE_CXX_COMPILER={tools / triplet}-clang++.exe")
        check_windows(library, "ARM64" if arch == "arm64" else "AMD64", tools / "llvm-readobj.exe")

    write_artifact(library, output_dir / args.target, esajpip)


if __name__ == "__main__":
    main()
