# JPEG 2000 and JPIP tests

From the repository root:

```sh
python3 extra/test/run_tests.py j2k
```

The suite uses loopback servers and needs no external network. Image memory comes from the bundled LWJGL
allocator, which reports leaks. The tests say what they check.

## Live retrieval

```sh
ant compile
python3 extra/test/j2k/run_j2k_tests.py --live
```

This retrieves an AIA 171 image, a movie that the ROB server creates if needed, and a Callisto day, through the actual JPIP
socket, client, disk cache and decoder. A service outage or a removed file fails the test.

- `J2KReaderTest`: levels of an image and frames of a movie, then the same from the disk cache with the connection aborted.
- `FrameDecoderTest`: the reader and decoder of a real timeline, with reconnection, retries, refused and conflicting responses, removal
  of the timeline, and movies with duplicate or unordered times. It replays the responses it has captured through a local server.
- `CallistoTest`: crops against a decode of the full image at all levels, the shared crop cache, and the days a view requests.

`--bridge PATH` uses a freshly built library instead of the one in `lib/jhv/<platform>/`, and `--live --cleaner` also checks
the cleanup of abandoned timelines, which depends on the garbage collector. To check only the crops, with a local day:

```sh
python3 extra/test/j2k/run_j2k_tests.py --callisto /path/to/day.jp2
```

Pixel hashes compare runs of the same decoder, so only the native comparison below is independent. Playback with
a full 8 GiB cache is not covered.

## Native validation

Run the OpenJPEG tests on the platform and architecture of the bridge with
JDK 25, Python 3 and the esajpip test fixtures. The runner compiles the Java
binding and tests in a temporary directory and packages the supplied bridge
in a JAR. This exercises the application’s resource loading with the bundled
bridge excluded from the classpath. The standard tests require neither server
build dependencies nor a second decoder.

```sh
python3 extra/test/j2k/check_native_build.py /path/to/bridge-directory --esajpip ../esajpip
```

The suite decodes each frame and resolution of the RGB, grayscale and JPX
fixtures. It compares crop bytes with the same rows of a full decode, checks
interleaved upgrades and jobs after source close, retries failed requests
and runs 200 open/decode/close cycles. File descriptor counts are checked
on Unix. Use `--images` followed by additional JP2 or JPX paths to expand
the corpus.

For an independent comparison, provide an external directory containing
`kdu_jni.jar` and the matching `libkdu_jni.dylib`, `libkdu_jni.so` or
`kdu_jni.dll`. Windows also needs `kdu_v7AR.dll`. Keep this directory outside
the application and build artifacts.

```sh
export KDU_VALIDATION_DIR=/path/to/reference-directory
python3 extra/test/j2k/check_native_build.py /path/to/bridge-directory --esajpip ../esajpip \
    --reference "$KDU_VALIDATION_DIR" --tolerance 8
```

Only `--reference` compiles `KakaduReference.java` and launches a separate
JVM with those dependencies. It compares dimensions and grid origins exactly
and allows an absolute per-byte difference of 8 by default. This tolerance
applies only to comparisons with the compositor. The compositor uses the raw
component for grayscale and palette indices and the rendered layer for color.

For JPIP replay on macOS and Linux, install the esajpip server build
dependencies and run

```sh
ESAJPIP=../esajpip bash extra/test/j2k/run_native_test.sh /path/to/movie.jpx
```

File arguments are optional. The shell runner builds the bridge and response
writer, checks remote readiness, continuation, cache entries, refusals and
pixels, and adds the reference comparison if `KDU_VALIDATION_DIR` is set.
It keeps build products in `tmp/j2k-native` or `BUILD`. The runner removes
temporary fixtures and responses on exit. Set `JHV_NATIVE_TEST_TIMEOUT` in
seconds to change the decoding timeout for a larger corpus.

With a 64 MiB Java heap, it also checks response parsing through the FFM binding:
every truncated prefix of a valid sample response, unknown classes, reserved headers,
overlong VBAS, a missing payload declared as nearly 2 GiB, and defined and invalid
EOR reasons. Native allocation is outside the Java heap limit; the missing-payload
case must return a refusal.
Response checks have a 30-second process timeout; fixture decoding has a separate
300-second timeout by default (600 seconds for replay), and compilation has a 60-second timeout.
Palette files generated in a temporary directory assert fixed RGBA bytes for channel
ordering, grayscale replication, signed and unsigned sample conversion, opaque alpha
and last-entry padding.
Every palette file must decode to the fixed raw indices 0,1,2,3. One eight-bit
palette file also runs the optional compositor comparison and concurrent-job lifetime checks;
the two-bit file uses its fixed index expectation because the compositor scales
two-bit samples to grayscale.
Short palette output buffers, signed indices and index depths above eight bits
must be rejected. The generated files are removed afterward.

## OpenJPEG decode benchmark

Build two Release bridges in separate directories with the same toolchain.
Pass their library paths and local JP2 files or a JPX movie to the runner.
For example, with the paths in `BASE` and `CANDIDATE`, use separate processes
for first visits, immediate upgrades and horizontal pans.

```sh
python3 extra/test/j2k/benchmark_openjpeg.py "$BASE" "$CANDIDATE" movie.jpx --frames 64
python3 extra/test/j2k/benchmark_openjpeg.py "$BASE" "$CANDIDATE" movie.jpx --frames 64 --levels 1 0
python3 extra/test/j2k/benchmark_openjpeg.py "$BASE" "$CANDIDATE" a.jp2 b.jp2 --levels 1 0 --interleave 2
python3 extra/test/j2k/benchmark_openjpeg.py "$BASE" "$CANDIDATE" callisto*.jp2 --pan 7776 2624
```

The runner reads the input files once before timing to warm the file cache.
It compares output geometry and SHA-256 for each request and reports
the median time per input file and level in `jhv_j2k_decode`, including local codestream copying. Opening,
job creation, output allocation, hashing and job release are outside the timer.
Levels are reductions, finest first at 0. With `--levels 1 0`, the level 0
row measures only the second decode of each frame. Add `--interleave 2` to
decode two previews before upgrading either frame. Groups follow input order,
so alternating files from two instruments simulates interleaved layers.
Pan width and step are in level pixels. Each bridge has its own persistent
decoder. The default one pass
avoids replaying the sequence through its native cache. Use `--rounds` for
repeated sequences and reverse the library arguments in a separate invocation
to check order effects. JHV's Java image cache and network are outside this test.
