# Preparing JPEG 2000 native libraries

JHelioviewer uses OpenJPEG for all JPEG 2000 decoding. `J2KNative` loads
`jhvj2k_opj` when the first JP2, JPX or JPIP source opens. The CMake target
`jhvj2k` links the esajpip client, its JPEG 2000 reader and its copy of
OpenJPEG. This build requires CMake 3.20 or
later and C11 and C++11 compilers. It runs without the esajpip server dependencies.

## Building

From the JHV root on macOS or Linux, build the local bridge with CMake.

```sh
cmake -S native/jpeg2000 -B tmp/j2k-native -DCMAKE_BUILD_TYPE=Release
cmake --build tmp/j2k-native --target jhvj2k --parallel
```

CMake writes the bridge directly into the build directory. It expects
`../esajpip` alongside JHV. For a different checkout, add
`-DESAJPIP=/path/to/esajpip` to the first command.

The manual `build-openjpeg-natives.yml` workflow takes full JHV and esajpip
commit IDs and builds macOS, Linux and Windows on x64 and ARM64. Choose
`all` for all six targets. Each job tests its bridge through Java 25 and
uploads an artifact containing the bridge and `build-info.txt` only.

For a local platform build with the same compiler and binary checks, run

```sh
python3 extra/jpeg2000/build_openjpeg.py macos-arm64 --esajpip ../esajpip --output /path/to/builds
python3 extra/test/j2k/check_native_build.py /path/to/builds/macos-arm64 --esajpip ../esajpip
```

Mac builds target macOS 13.0. Linux releases use the digest-pinned
manylinux2014 images in the workflow, glibc 2.17 and static GNU runtimes.
The macOS and Linux bridges export only the `jhv_j2k_*` API. Release builds
strip local symbols at link time. Use `RelWithDebInfo` for profiling.
Windows requires Ninja and LLVM-MinGW UCRT. Set `LLVM_MINGW_ROOT` to the
unpacked toolchain. Each build record includes source revisions, local
change indicators, compiler versions and a SHA-256 checksum.

## Staging and release

Place each validated bridge and build record in a directory under the build
root named `macos-arm64`, `macos-x64`, `linux-x64`, `linux-arm64`,
`windows-x64` or `windows-arm64`. Run

```sh
python3 extra/jpeg2000/prepare_natives.py /path/to/builds /path/to/staged-natives
```

Staging requires all six targets by default. To stage a subset, pass
`--platform` once per target. The script verifies every selected build
record and checksum before writing any files. Use an empty staging directory.
Review the staged files, copy the `jhv` subtree into `lib`
and run `python3 extra/licenses/sync_licenses.py` to refresh the inventory.

## Decoder behavior

The OpenJPEG bridge keeps a decoder
workspace for each concurrent decode, with up to eight worker threads, and reuses
it for later decodes. It prefers a workspace whose active cache served the frame,
then one whose spare cache served it, then one whose frame references have expired.
When a source and its last job
are gone, the bridge releases surplus idle workspaces whose frames have all
expired. It keeps one workspace warm between sources. A returning lease
replaces that workspace if both its frame references expired in the meantime.
Each workspace can keep two 8 MiB Tier-1 caches when preview requests overlap.
Both use the same workers and verify the compressed bytes on every block hit.
The most recent local codestream stays in the existing input buffer for upgrades
and pans. Local files must remain immutable until close. Weak frame references
prevent reuse after closing and reopening a source. Each JPIP decode still
uses its own reconstruction.

OpenJPEG keeps all coding passes. Local inspection reads tile-part COD/COC
headers to bound the advertised resolutions, skipping packet data. JPIP
reconstruction uses the served profile's main-header parameters.

See [the test guide](../test/j2k/README.md#native-validation) for exact
crop checks, JPIP replay and the optional independent comparison.
