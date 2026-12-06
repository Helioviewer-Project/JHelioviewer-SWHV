#!/usr/bin/env python3
"""Build JNISpice N0067 with the platform C compiler and JDK headers."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile


HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
PLATFORMS = {
    "macos-arm64": ("macos-arm64", "libJNISpice.dylib"),
    "macos-x64": ("macos-amd64", "libJNISpice.dylib"),
    "linux-x64": ("linux-amd64", "libJNISpice.so"),
    "linux-arm64": ("linux-arm64", "libJNISpice.so"),
    "windows-x64": ("windows-amd64", "JNISpice.dll"),
    "windows-arm64": ("windows-arm64", "JNISpice.dll"),
}
MACOS_MINIMUM = {"macos-arm64": "13.0", "macos-x64": "10.15"}


def manifest():
    return json.loads((HERE / "jnispice.json").read_text())


def output(*command):
    return subprocess.check_output(command, text=True).strip()


def check_library(library, target):
    resource, name = PLATFORMS[target]
    reference = ROOT / "lib/jhv" / resource / name
    if target.startswith("linux-"):
        architecture = "AArch64" if target == "linux-arm64" else "Advanced Micro Devices X86-64"
        header = output("readelf", "-h", str(library))
        if not re.search(rf"Machine:\s+{architecture}\b", header) or not re.search(r"Class:\s+ELF64\b", header):
            raise ValueError(f"JNISpice architecture does not match {target}")
        versions = output("readelf", "--version-info", str(library))
        requirements = re.findall(r"\bGLIBC_(\d+)\.(\d+)(?:\.(\d+))?", versions)
        if not requirements or any(tuple(int(v or 0) for v in version) > (2, 17, 0) for version in requirements):
            raise ValueError("JNISpice exceeds the glibc 2.17 baseline. Build in manylinux2014.")
        dependencies = set(re.findall(r"\(NEEDED\).*?\[(.*?)\]", output("readelf", "-d", str(library))))
        if dependencies - {"libc.so.6", "libm.so.6"}:
            raise ValueError(f"Unexpected JNISpice dependencies: {sorted(dependencies)}")
        exports = ("readelf", "--dyn-syms", "--wide")
        pattern = r"^\s*\d+:\s+[0-9a-f]+\s+\d+\s+\S+\s+\S+\s+\S+\s+\d+\s+(Java_\w+)\s*$"
        if target == "linux-arm64":
            reference = ROOT / "lib/jhv/linux-amd64" / name
    elif target.startswith("macos-"):
        architecture = "arm64" if target == "macos-arm64" else "x86_64"
        deployment = re.escape(MACOS_MINIMUM[target])
        if (output("lipo", "-archs", str(library)) != architecture
                or not re.search(rf"\bminos\s+{deployment}\b", output("otool", "-l", str(library)))):
            raise ValueError(f"Unexpected JNISpice architecture or macOS baseline for {target}")
        exports = ("nm", "-gUj")
        pattern = r"^_(Java_\w+)$"
    else:
        if not os.environ.get("LLVM_MINGW_ROOT"):
            raise ValueError("Set LLVM_MINGW_ROOT to an unpacked LLVM-MinGW toolchain for PE inspection")
        readobj = Path(os.environ["LLVM_MINGW_ROOT"]) / "bin/llvm-readobj.exe"
        machine, minor = ("ARM64", 2) if target == "windows-arm64" else ("AMD64", 0)
        headers = output(str(readobj), "--file-headers", "--coff-imports", str(library))
        if (not re.search(rf"\bMachine: IMAGE_FILE_MACHINE_{machine}\b", headers)
                or not re.search(r"MajorSubsystemVersion:\s+6\b", headers)
                or not re.search(rf"MinorSubsystemVersion:\s+{minor}\b", headers)):
            raise ValueError(f"JNISpice must be a {target} DLL with subsystem version 6.{minor}")
        if re.search(r"(?m)^\s*Name: (?:VCRUNTIME|MSVCP|MSVCRT|ucrtbase|api-ms-win-crt-|libgcc).*\.dll$",
                     headers, re.IGNORECASE):
            raise ValueError("JNISpice must link the Windows compiler runtime statically")
        exports = (str(readobj), "--coff-exports")
        pattern = r"^[ \t]*Name: (Java_\w+)$"
        reference = ROOT / "lib/jhv/windows-amd64" / name
    actual = set(re.findall(pattern, output(*exports, str(library)), re.MULTILINE))
    expected = set(re.findall(pattern, output(*exports, str(reference)), re.MULTILINE))
    if not expected or actual != expected:
        raise ValueError(f"JNI export mismatch. Missing: {sorted(expected - actual)}. Extra: {sorted(actual - expected)}.")
    return len(actual)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("target", choices=PLATFORMS)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    target = args.target
    resource, name = PLATFORMS[target]
    machine = platform.machine().lower()
    options = []
    if target.startswith("macos-"):
        if platform.system() != "Darwin":
            parser.error("macOS builds require macOS")
        jdk_platform = "darwin"
        architecture = "arm64" if target == "macos-arm64" else "x86_64"
        options = ["-DCMAKE_OSX_ARCHITECTURES=" + architecture, "-DCMAKE_OSX_DEPLOYMENT_TARGET=" + MACOS_MINIMUM[target]]
    elif target.startswith("linux-"):
        machines = ("aarch64", "arm64") if target == "linux-arm64" else ("x86_64", "amd64")
        if platform.system() != "Linux" or machine not in machines:
            parser.error(f"{target} builds require a matching Linux host")
        jdk_platform = "linux"
    else:
        if platform.system() != "Windows":
            parser.error("Windows builds require Windows")
        jdk_platform = "win32"
        architecture = "ARM64" if target == "windows-arm64" else "x64"
        options = ["-G", "Visual Studio 18 2026", "-A", architecture]
    java_home = Path(os.environ.get("JAVA_HOME", ""))
    jdk = java_home / "include"
    if not java_home.is_absolute() or not (jdk / "jni.h").is_file() or not (jdk / jdk_platform / "jni_md.h").is_file():
        parser.error(f"JAVA_HOME must point to a JDK with {jdk_platform} JNI headers")

    source_info = manifest()
    archive = HERE / f"jnispice-{source_info['version']}.tar.xz"
    if hashlib.sha256(archive.read_bytes()).hexdigest() != source_info["archive_sha256"]:
        raise ValueError("JNISpice source checksum mismatch")
    destination = args.output.resolve()
    destination.mkdir(parents=True, exist_ok=True)
    commands = []

    def run(command):
        commands.append(list(map(str, command)))
        subprocess.run(command, check=True)

    with tempfile.TemporaryDirectory(prefix="jnispice-", dir=destination) as temporary:
        work = Path(temporary)
        with tarfile.open(archive) as source:
            source.extractall(work, filter="data")
        source_root = work / "JNISpice"
        overrides = work / "overrides" / ("windows-x64" if target.startswith("windows-") else target)
        if overrides.is_dir():
            shutil.copytree(overrides, source_root, dirs_exist_ok=True)
        if target.startswith("windows-"):
            # Keep the isatty declaration from the Microsoft CRT headers.
            for path in (source_root / "include/fio.h", source_root / "src/cspice/fio.h"):
                before = "extern int isatty(int);"
                contents = path.read_text(encoding="latin-1")
                if contents.count(before) != 1:
                    raise ValueError(f"Unexpected isatty declaration in {path}")
                path.write_text(contents.replace(before, "#ifndef _WIN32\n" + before + "\n#endif"), encoding="latin-1")
        build = work / "build"
        prefix = work / "install"
        run(["cmake", "-S", HERE, "-B", build, "-DCMAKE_BUILD_TYPE=Release",
             "-DJNISPICE_SOURCE:PATH=" + source_root.as_posix(),
             "-DJNISPICE_JDK_INCLUDE:PATH=" + jdk.as_posix(),
             "-DJNISPICE_JDK_PLATFORM=" + jdk_platform, *options])
        run(["cmake", "--build", build, "--config", "Release", "--parallel",
             os.environ.get("CMAKE_BUILD_PARALLEL_LEVEL", str(min(os.cpu_count() or 1, 8)))])
        run(["cmake", "--install", build, "--config", "Release", "--prefix", prefix])
        library = prefix / name
        if target.startswith("linux-"):
            run(["strip", "--strip-unneeded", library])
        count = check_library(library, target)
        record = {
            "platform": target, "source": source_info, "commands": commands,
            "compiler": (build / "compiler.txt").read_text().strip(), "jni_exports": count,
            "bytes": library.stat().st_size, "sha256": hashlib.sha256(library.read_bytes()).hexdigest(),
        }
        if target.startswith("linux-"):
            toolkit = output(sys.executable, "-c", "import ctypes, sys\n"
                             "version = ctypes.CDLL(sys.argv[1]).tkvrsn_c\n"
                             "version.argtypes = [ctypes.c_char_p]\nversion.restype = ctypes.c_char_p\n"
                             "print(version(b'TOOLKIT').decode('ascii'))", str(library))
            if toolkit != "CSPICE_" + source_info["version"]:
                raise ValueError(f"Unexpected CSPICE version: {toolkit}")
            record.update(libc=output("getconf", "GNU_LIBC_VERSION"), toolkit_version=toolkit)
        installed = destination / resource / name
        installed.parent.mkdir(parents=True, exist_ok=True)
        library.replace(installed)
        (destination / "builds.json").write_text(json.dumps([record], indent=2) + "\n")
    print(f"Built {target}: {installed} ({count} JNI exports)", flush=True)


if __name__ == "__main__":
    main()
