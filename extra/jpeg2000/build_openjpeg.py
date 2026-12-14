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


def output(*command):
    return subprocess.check_output(command, universal_newlines=True).strip()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", choices=("macos-arm64", "macos-x64", "linux-x64", "linux-arm64",
                                           "windows-x64", "windows-arm64"))
    parser.add_argument("--esajpip", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True, help="parent of platform artifact directories")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    esajpip = args.esajpip.resolve()
    destination = args.output.resolve() / args.target
    build = args.output.resolve() / (args.target + "-build")
    options = []
    if args.target.startswith("macos-"):
        if platform.system() != "Darwin":
            parser.error("macOS builds require macOS")
        architecture = "arm64" if args.target == "macos-arm64" else "x86_64"
        options = ["-DCMAKE_OSX_ARCHITECTURES=" + architecture, "-DCMAKE_OSX_DEPLOYMENT_TARGET=13.0"]
        name = "libjhvj2k_opj.dylib"
    elif args.target.startswith("linux-"):
        linux_arm64 = args.target == "linux-arm64"
        machines = ("aarch64", "arm64") if linux_arm64 else ("x86_64", "amd64")
        if platform.system() != "Linux" or platform.machine().lower() not in machines:
            parser.error(f"{args.target} builds require a matching Linux host")
        elf_architecture = "ARM aarch64" if linux_arm64 else "x86-64"
        options = ["-DCMAKE_SHARED_LINKER_FLAGS=-static-libgcc -static-libstdc++"]
        name = "libjhvj2k_opj.so"
    else:
        if platform.system() != "Windows":
            parser.error("Windows builds require Windows")
        if not os.environ.get("LLVM_MINGW_ROOT"):
            parser.error("Set LLVM_MINGW_ROOT to an unpacked LLVM-MinGW UCRT toolchain")
        tools = Path(os.environ["LLVM_MINGW_ROOT"]).resolve() / "bin"
        processor = "aarch64" if args.target == "windows-arm64" else "x86_64"
        machine = "ARM64" if args.target == "windows-arm64" else "AMD64"
        triplet = f"{processor}-w64-mingw32"
        # Strip before LLD generates the PE build ID from ThinLTO's path-dependent symbols.
        options = ["-G", "Ninja", "-DCMAKE_SYSTEM_NAME=Windows", "-DCMAKE_SYSTEM_PROCESSOR=" + processor,
                   "-DCMAKE_C_COMPILER=" + str(tools / f"{triplet}-clang.exe"),
                   "-DCMAKE_CXX_COMPILER=" + str(tools / f"{triplet}-clang++.exe"),
                   "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,--strip-all"]
        name = "jhvj2k_opj.dll"

    subprocess.run(["cmake", "-S", str(root / "native/jpeg2000"), "-B", str(build),
                    "-DCMAKE_BUILD_TYPE=Release",
                    "-DESAJPIP_CLIENT_ONLY=ON", "-DESAJPIP=" + str(esajpip), *options], check=True)
    subprocess.run(["cmake", "--build", str(build), "--target", "jhvj2k", "--parallel",
                    os.environ.get("CMAKE_BUILD_PARALLEL_LEVEL", "8")], check=True)
    library = build / name
    if args.target.startswith("macos-"):
        if output("lipo", "-archs", str(library)) != architecture:
            raise ValueError("unexpected macOS bridge architecture")
        if "kdu" in output("otool", "-L", str(library)).lower().split("\n", 1)[-1]:
            raise ValueError("unexpected Kakadu dependency")
        headers = output("otool", "-l", str(library))
        if not re.search(r"\bminos\s+13\.0\b", headers):
            raise ValueError("bridge must target macOS 13.0")
    elif args.target.startswith("linux-"):
        if not re.search(r"ELF 64-bit.*" + elf_architecture, output("file", str(library))):
            raise ValueError(f"bridge is not {args.target}")
        versions = re.findall(r"\bGLIBC_(\d+)\.(\d+)(?:\.(\d+))?", output("readelf", "--version-info", str(library)))
        if any(tuple(int(value or 0) for value in version) > (2, 17, 0) for version in versions):
            raise ValueError("bridge requires a glibc newer than 2.17")
        dynamic = output("readelf", "-d", str(library))
        if "kdu" in dynamic.lower():
            raise ValueError("unexpected Kakadu dependency")
        if "libstdc++" in dynamic or "libgcc_s" in dynamic:
            raise ValueError("GNU runtimes must be linked statically")
    else:
        headers = output(str(tools / "llvm-readobj.exe"), "--file-headers", "--coff-imports", str(library))
        if (not re.search(rf"\bMachine: IMAGE_FILE_MACHINE_{machine}\b", headers)
                or not re.search(r"MajorSubsystemVersion:\s+5\b", headers)
                or not re.search(r"MinorSubsystemVersion:\s+2\b", headers)):
            raise ValueError(f"bridge must be a {args.target} DLL with subsystem version 5.2")
        if (not re.search(r"(?m)^\s*SymbolCount: 0$", headers)
                or not re.search(r"(?m)^\s*DebugRVA: 0x0$", headers)
                or not re.search(r"(?m)^\s*DebugSize: 0x0$", headers)):
            raise ValueError("bridge must be stripped at link time")
        if re.search(r"(?im)^\s*Name: (?:libgcc|libstdc\+\+|libwinpthread|libc\+\+|libunwind|kdu).*\.dll$", headers):
            raise ValueError("unexpected Windows runtime or Kakadu dependency")

    destination.mkdir(parents=True, exist_ok=True)
    shutil.copy2(str(library), str(destination / name))
    records = []
    for label, checkout in (("JHV", root), ("esajpip", esajpip)):
        records.append(label + ": " + output("git", "-C", str(checkout), "rev-parse", "HEAD"))
        if output("git", "-C", str(checkout), "-c", "core.fsmonitor=false", "status", "--porcelain"):
            records.append("  working tree has local changes")
    records.append(output("cmake", "--version").splitlines()[0])
    cache = (build / "CMakeCache.txt").read_text()
    compiler = re.search(r"^CMAKE_CXX_COMPILER:[^=]+=(.+)$", cache, re.MULTILINE).group(1)
    records.append(output(compiler, "--version").splitlines()[0])
    records.append(hashlib.sha256(library.read_bytes()).hexdigest() + "  " + name)
    (destination / "build-info.txt").write_text("\n".join(records) + "\n")
    print("Created " + str(destination / name))


if __name__ == "__main__":
    main()
