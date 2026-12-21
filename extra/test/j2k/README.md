# JPEG 2000 and JPIP tests

The offline and live runner requires JDK 25, Python 3, and compiled JHV classes.
From the repository root:

```sh
ant compile
python3 extra/test/j2k/run_j2k_tests.py
```

The default suite uses loopback servers and needs no external network or JPEG 2000
native library. It also checks shared time indexing (`TimeMapTest`), frame selection,
synthesis and decoder delivery (`FramesTest`), request intervals and sampling
(`ImageRequestSettingsTest`), and local FITS loading
(`FramesLoadTest` and `LayerLoadTest`). The runner copies committed FITS inputs and creates
a ZIP in its temporary directory. Image-memory checks use the bundled LWJGL native allocator:

- Decode scheduling: repeated keys reuse running work or a result awaiting its EDT callback,
  with the latest delivery context. Checks cover A-B-A, failure/retry, invalidation,
  independent progress of different tasks, and unchanged unkeyed submission behavior.
- Image memory: cache invalidation, replacement and eviction release native buffers without
  repainting or garbage collection; layer slots and queued deliveries retain their own references,
  and the last release frees the pixels. Weighted LRU eviction follows recency rather than frequency.
  A full-cache, 512-frame playback check changes resolution with equally scaled images and budget;
  all new frames must be cache hits from the second loop onward.
  Retaining or releasing an already released image must throw with Java assertions disabled.
  Native image writers clear every pixel, transfer ownership at finish, and release their input
  immediately if filtering fails.
  `FramesTest` runs the real decoder with an in-memory source: a replaced timeline's running
  result is freed, including when disposal interrupts a decode that still returns pixels;
  queued cache-hit deliveries are skipped after replacement, a filter change
  or disposal. Closing the timeline frees the cached pixels without GC.
- HTTP streams: fixed-length and chunked bodies, response boundaries,
  zero-length reads at EOF, premature EOF, draining a chunked body on close, and no second
  read after a timeout in chunk framing or payload.
- Socket: a local server checks the channel request and its response framing, refused
  channels, the metadata and frame request lines, two requests sent ahead with their bodies
  returned in order, plain, gzip and deflate bodies decoded beyond the receive buffer,
  compression framing split across chunks, graceful channel close,
  aborting a stalled response without sending another request, and a stalled handshake
  interrupted on a virtual thread, which must close TCP.
- Cache: failure to create the directory or acquire its `.lock` file leaves caching disabled
  without repeated logging. With the lock released: legacy directory cleanup, entries by level,
  replacement only by a finer level, empty blocks and Unicode keys, rejection and cleanup of
  corrupt/truncated/CRC32C header-and-payload bit-flipped files, key-mismatch isolation, 7-day expiry and lazy
  mtime refresh, sweep and automatic size-cap eviction, orphan temp-file cleanup, interrupted
  read/store safety, clear/close coordination, reopen persistence, removal and concurrent access.
  The test verifies that its cache stays beneath its temporary directory. On non-Windows hosts,
  it also runs with Windows cache-path selection enabled. The runner isolates both `user.home`
  and `java.io.tmpdir`; Windows requires an ASCII temporary path and fails before testing otherwise.
- Resolution selection: exact dimensions, one pixel above and below each boundary,
  either axis of a rectangular image, a single level and progressive completion.
  These checks exercise `getNextLevel`, not every resolution-selection method.
- Reader continuation: progressing byte-limited responses continue, stalled byte- or
  quality-limited responses stop, unexpected EOR reasons fail, and interruption prevents
  another request. These checks supply response summaries without invoking the native parser.
- Retry pause: no pause before the first retry, a pause before each later retry.
  The check calls `J2KReader.pauseBeforeRetry` on an interrupted thread, without timing
  assertions; it tests the helper's decision, not the reader loop.
- Local loading: all three distinct FITS frames are delivered at their own dimensions with
  distinct pixels; duplicate timestamps, ZIP expansion, unreadable files, directory loads,
  readiness futures and cancellation are checked through the real loader and layer registry.

Compilation and each default test process have a 60-second timeout.

To also retrieve from ROB using the actual JPIP socket, client, disk cache and decoder:

```sh
python3 extra/test/j2k/run_j2k_tests.py --live
```

The native tests use the OpenJPEG bridge in `lib/jhv/<platform>/`.
Use `--bridge PATH` to put a freshly built library ahead of the bundled one on the test classpath.
GC-dependent abandoned-timeline cleanup is opt-in with `--live --cleaner`.
The live decoder test has a 480-second internal deadline,
with a 510-second process timeout so it can report its own failure first.

`J2KReaderTest` shares reader setup, raw decoding and cache restoration checks for an image
and a movie. The single-frame fixture is an AIA 171 image from September 9, 2026. It retrieves
levels 2 and 0 through the reader and checks completion and the persisted level after each.
A second session restores from the disk cache after closing and reopening
its manager. Its socket is aborted after the metadata and the first coarse level, so the
tested resolutions cannot be downloaded again. Metadata and decoded pixel hashes are compared
between the sessions, not pinned across KDU versions. The reader test process has a
360-second timeout. A service outage or removed fixture fails the test, rather than
silently skipping it.

The live suite requests a fixed ROB movie through the `getJPX` API so the server creates
it if needed, then uses the returned JPIP URI. It compares the first four frames using sequential
requests without the reader, the actual reader prefetch pump, reopened disk-cache restoration
with the socket aborted, and a session in which one cache entry is replaced by a block the
client refuses (the frame is fetched and stored again). The pump is invoked directly without a
GUI view, while its worker remains idle. Completed or restored frames must reset
the reader's consecutive failure count within the pass.

The already downloaded Callisto file is also opened through `ImageLayerLoader` as a local
image timeline: it must be complete without downloading, deliver its source's full-resolution
pixels, and close its native source after removal. This tests the local integration path,
not solar metadata correctness. The single AIA image is downloaded through the running reader
at level 0; the reader must exit, and two subsequent displays must still deliver correct pixels.

The same movie is then opened as a real timeline with its decoder, headless, with its reader thread. Paused and
first shown at its coarsest level, which opening already completed, the movie must still
download; a finer level of the shown frame must be fetched and delivered by the reader's
refresh. With the player in its playing state, the test selects frames explicitly and
downloads the whole movie at a coarse level twice, once with the connection aborted
after a third of the frames; the reader must reconnect and the pixels of
every delivered frame must match a direct decode of that source frame at the same level,
and match between the two runs.
Reader refreshes must use the latest viewpoint and requested resolution after zooming out,
even when a finer window finishes late. A refresh after the decoder has moved to another
timeline must deliver nothing.

`J2KFixture` captures opening responses and small windows for two frames in memory,
then replays them through a local server. There are no committed replay fixtures;
these checks require `--live` to obtain the captures. The server holds both replies
until the prefetch pump has sent two requests.
The real `signal()` method queues newer work, then both replies are released: the pump must
consume them and yield without requesting a third frame. Its worker stays unstarted for this check;
the test does not replace the signal queue. Repeated decodes of the complete coarse level must
match before, during and after ingestion of the finer responses. A separate check leaves a frame
response unanswered, removes the timeline, and requires TCP, the reader and the native source
to close within bounded waits. The same captures drive the retry and refusal checks.
Two failed passes must recover, with a measured pause before the second retry. The offline
check covers the first retry's no-pause decision; the live check has no upper elapsed-time
assertion on that retry because scheduling stalls are not reader-imposed pauses.
Fourteen consecutive failed passes must exhaust retries and log the cause once,
even when every pass accepts byte-limited data before failing. A conflicting response must stop
the reader and purge this source's disk entries while preserving an unrelated entry. Equal-length
timestamp edits create duplicate and out-of-order frames: both movies must be rejected with
the offending frame indices and timestamps, and their connections must close before background
downloading starts. Ordered movies retain their per-frame disk keys.

The live suite also downloads a Callisto JP2 through the ROB API and checks horizontal
crops at the origin, interior, and right edge against a full-image decode. It exercises
all six Callisto resolution levels (0 through 5), including nonaligned requested regions.
At the same level, OpenJPEG can copy the displayed overlap and decode
only the exposed edge. The test checks both pan directions, a
one-column move, a return to the start of the day, a contained crop,
expansion on both sides and a disjoint jump against the full image. It also
checks that the previous pixels stay unchanged.

To run just the crop portion of the native radio checks after the offline
suite, supply a local day.

```sh
python3 extra/test/j2k/run_j2k_tests.py --callisto /path/to/day.jp2
```

Full-image hashes are printed for comparison when changing the decoder. These checks cover
crop/full-image consistency, not independent pixel correctness or RGB composition. The Callisto test process has a 180-second timeout.
The live run uses the same fixture to check the shared radio crop cache under its 438 MiB byte budget:
values are soft so GC can reclaim unused crops
under memory pressure, and eviction follows recency across seven days.
Removing a day purges only its crops, and removed days cannot accept late decode results.
Displayed scalar pixels survive eviction and LUT changes. Fine and coarse crops are drawn
into a software image; every painted pixel must lie in the expected time/frequency rectangle.
A one-day view requests that day and its neighbours; a two-day view ending at midnight
requests those two days and their neighbours. Panning to an earlier month drops the old
requests, and disabling the layer clears the new ones; their download threads must stop. Immutable fixture arrays are reused
across day entries to exercise cache weights without allocating 438 MiB of pixels.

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

The Python runners put generated files in temporary directories and clean them up
on normal exit. The offline/live runner isolates both application settings and
caches beneath its temporary directory.

This suite does not cover all reader lifecycle races, GUI rendering, all HTTP framing errors,
or GUI playback with 8 GiB of actual cached pixels. Live pixel hashes compare runs
of the same decoder, while the optional reference test uses an independent compositor.
The offline frame-decoder check verifies reduced-grid RHEF placement, retention of the
original image bounds used by cutouts, and reuse of that result on a cache hit.
Resolution checks include even and odd dimensions, nonzero origins and unequal
physical pixel sizes. The optional comparison also verifies each level against the reference codestream geometry.
The separate OpenGL suite (`python3 extra/test/run_tests.py opengl`) compares reduced
ramps with a full-resolution reference in every projection mode, including sharpening,
difference images at different levels, and unchanged detector-mask and slit coverage.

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
