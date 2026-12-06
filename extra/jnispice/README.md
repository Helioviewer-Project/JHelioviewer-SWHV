# Build JNISpice

Run the [native-library workflow](../../.github/workflows/build-native-libraries.yml)
after the workflow and source commit are available on GitHub. Supply the full
source commit SHA.

```sh
gh workflow run build-native-libraries.yml -f library=jnispice -f target=all -f jhv_commit=FULL_COMMIT_SHA
```

The workflow builds for `macos-arm64`, `macos-x64`, `linux-arm64`, `linux-x64`,
`windows-x64`, and `windows-arm64`. With `library=all` and `target=all`, it
builds all three native libraries for each of the six targets.

JNISpice uses the JDK's platform JNI headers and the platform C compiler.
Linux builds use pinned manylinux2014 images with glibc 2.17. macOS builds use
Apple Clang and preserve the bundled deployment targets. Both Windows targets use
Visual Studio 2026 and link the C runtime statically. Set `LLVM_MINGW_ROOT` to
the unpacked LLVM-MinGW toolchain for `llvm-readobj` to inspect the Windows DLLs.

The builder checks the binary architecture, minimum system requirements, and
JNI exports. Validation uses JDK 25 to compile and run `astronomy` with the
staged candidate, bundled `jnispice.jar`, and test kernels. The
`jhv-jnispice-TARGET` artifact includes the library, SPICE notice, build and
validation records, test logs, and `SHA256SUMS`.

For example, build and check the macOS ARM64 candidate with `JAVA_HOME` pointing
at JDK 25.

```sh
python3 extra/jnispice/build.py macos-arm64 --output /path/to/output
python3 extra/jnispice/check_build.py /path/to/output --platform macos-arm64
```

## Recreate the source bundle

`jnispice.json` records the upstream N0067 archive names, URLs, and hashes. The
bundle includes C sources and headers for CSPICE, support and test utilities, and
the JNI wrapper. The Linux JNISpice package supplies the common source files.
The NAIF macOS and Windows packages supply their platform differences. macOS
ARM64 uses the Intel JNI wrapper with the NAIF ARM64 CSPICE platform files.
Windows ARM64 uses the same NAIF Windows platform sources as Windows x64.
The distribution rules are in [SPICE.txt](../../resources/licenses/SPICE.txt).

Save the four upstream archives under the names in `jnispice.json`, then run
the packaging script. Compare the printed SHA-256 with `archive_sha256`.

```sh
python3 extra/jnispice/package_sources.py /path/to/upstream-archives /path/to/jnispice-N0067.tar.xz
```
