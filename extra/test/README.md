# JHV tests

Run the routine regression tests from the repository root:

```sh
python3 extra/test/run_tests.py
```

This compiles JHV, then runs about 70 tests, one on each processor, in about 8 seconds. It needs Python 3, JDK 25, Ant, and
the FFmpeg binaries of `lib/jhv/<platform>/` (`git lfs pull`). Tests render offscreen through ANGLE, open loopback sockets,
and never contact other hosts. Each has its own home and temporary directory, so the settings and caches of JHV stay as they are.
The runner prints the output only of tests that fail, and exits nonzero if any did.

```sh
python3 extra/test/run_tests.py j2k timelines            # some suites
python3 extra/test/run_tests.py --no-build --verbose uri # no ant compile, all output
python3 extra/test/run_tests.py --jobs 1                 # one at a time
python3 extra/test/run_tests.py --coverage               # report in tmp/coverage/index.html
```

## Suites

| Suite | What it checks | Default |
| --- | --- | --- |
| `app` | The program itself: start with a saved state and a file, image request, screenshot, movie and exit | Yes |
| `opengl` | Image, grid, model, text, chart and eclipse rendering, movie capture and recording, and context loss, on production ANGLE | Yes |
| `event` | HEK parsing, event database, filters, downloads and SWEK configuration | Yes |
| `j2k` | Image memory, filters, frame loading, JPIP cache, HTTP and proxies, and JPEG 2000 decoding | Yes |
| `commands` | State and SAMP parameters, time parsing, recording and timers | Yes |
| `astronomy` | SPICE, positions, stars and occultation, against independent references | Yes |
| `timelines` | HAPI and CDF data, caching, export, chart lines and TimeHeight | Yes |
| `loading` | Archive searches, files sent through SAMP, and PFSS field lines | Yes |
| `uri` | FITS pixels, cubes and series | Yes |
| `model` | 3D models and SunJSON | Yes |
| `wcs` | The WCS adapter and instrument headers | Yes |
| `maintenance` | License synchronization and the FFmpeg updater, with mocked downloads | Yes |
| `sidebar` | The real Layers pane and Inspector. Opens windows and takes the focus, so run it on an idle desktop | No |
| `shaders` | GLSL syntax and linking. Needs `glslangValidator` | No |
| `fragments` | Production image shaders against Astropy. Needs Electron, NumPy, Astropy and Pillow | No |
| `wcs-metadata` | Metadata read by Java against a Python implementation. Needs NumPy, Astropy and Pillow | No |
| `wcs-reference` | That Python implementation against Astropy. No production code | No |

## Production areas to tests

Paths are relative to `src/org/helioviewer/jhv/` unless they start at the repository root. Run the suites of every area that a change touches.
Tests are named after what they check; read their assertions before taking a pass as evidence for a particular change.

| Production area | Suites | Not covered |
| --- | --- | --- |
| `source/RasterSource`, `image/`, `layers/FrameDecoder`, `layers/Frames`, `time/TimeMap`, `thread/LatestWorker` | `j2k`, `opengl` | |
| `JHelioviewer`, `app/state/CommandLine`, `app/AppInit`, `opengl/AnglePbuffer`, `thread/QueueUiThread`, `io/LoadSources`, `io/APIRequest` | `app` | Start with windows, and `-request` |
| `app/state/Load`, `layers/ImageLayerLoader`, `layers/ImageLayer`, `layers/Layers`, `io/ImageRequestSettings`, `io/FileUtils` | `j2k`, `uri`, `loading` | |
| `source/jpip/`, `source/J2KReader`, `io/NetClientRemote`, `io/ProxySettings` | `j2k` | TLS, and [live retrieval](j2k/README.md) |
| `source/J2KSource`, `source/J2KNative`, `timelines/radio/`, `native/jpeg2000/`, `extra/jpeg2000/` | `j2k` | JPX movies, tiles and overrides: [native checks](j2k/README.md#native-validation) and `run_j2k_tests.py --live` |
| `source/FITS*`, `metadata/DetectorMask`, `native/fits/`, `extra/cfitsio/` | `uri`, `opengl` | Other platforms: [native checks](../cfitsio/README.md) |
| `metadata/`, `wcs/`, `native/wcs/`, `extra/wcs/` | `wcs`, `wcs-metadata`, `opengl` | Other platforms: [native checks](../wcs/README.md) |
| `lib/jhv/glsl/image*.frag`, `opengl/GLSLImageShader` | `shaders`, `opengl`, `fragments` | [WCS checks](wcs/README.md) |
| `opengl/`, `layers/grid/`, `display/`, `input/Interaction`, `layers/ImageLayers`, `annotation/`, `layers/ConnectionLayer`, other `lib/jhv/glsl/` | `shaders`, `opengl`, `commands` | [Canvas](manual-checks.md#canvas-timelines-and-recording) |
| `opengl/SdfTextRenderer`, `opengl/GLText`, `lib/jhv/sdf/`, `extra/font/` | `opengl` | |
| `opengl/model/`, `layers/ModelLayer`, `io/DataUri` | `model`, `opengl` | |
| `layers/connect/` | `model`, `opengl` | |
| `opengl/GLChart`, `opengl/GLTimeline`, `opengl/GLGrab`, `movie/` | `app`, `opengl`, `commands` | [Encoded movies](manual-checks.md#canvas-timelines-and-recording) |
| `gui/AngleCanvas`, `opengl/angle/`, `gui/AwtInputAdapter`, `native/macos/`, `timelines/TimelineChart` | `sidebar`, `opengl` | [Canvas](manual-checks.md#canvas-timelines-and-recording), [Metal host](manual-checks.md#macos-metal-host), [Linux](manual-checks.md#linux-desktop) |
| `timelines/`, `time/RequestCache` | `timelines`, `opengl`, `sidebar` | [Mouse interaction](manual-checks.md#canvas-timelines-and-recording) |
| `event/`, `layers/SWEKLayer`, `layers/swek/`, `timelines/EventTimelineLayer`, `io/JSONUtils`, `lib/jhv/settings/SWEK.json` | `event`, `sidebar` | Live HEK: `event/check_hek_server.py` |
| `layers/PfssLayer`, `layers/pfss/` | `loading`, `sidebar` | List download and cache |
| `astronomy/`, `layers/viewpoint/`, `layers/ViewpointLayer`, `layers/TimestampLayer`, `math/`, `lib/jhv/data/stars.bin`, `extra/carrington/` | `astronomy`, `opengl`, `commands` | Live position server |
| `io/samp/`, `app/state/`, `app/Completion` | `app`, `commands`, `loading` | Restoring a saved session with timelines and annotations |
| `io/catalog/`, `io/PunchClient`, `io/SoarClient`, `io/SynopticClient` | `loading` | The clients' queries and the [dialogs](manual-checks.md#dialogs-and-status-bar) |
| `io/DataSources*`, `gui/dialog/DataSourcesTree`, `gui/dialog/ImageDialog` | `sidebar`, `app` | Live catalogs |
| `thread/UiTimer`, `time/CalendarModel`, `io/TimeParser`, `io/Directories` | `commands`, `j2k` | Windows filesystem behavior |
| `layers/selector/`, `layers/filters/`, `timelines/gui/`, `gui/MainFrame`, `gui/MenuBar`, `gui/time/`, `gui/component/` | `sidebar` | [Sidebar, Inspector and menus](manual-checks.md#sidebar-inspector-and-menus) |
| `gui/dialog/`, `app/Message`, `app/JHVUncaughtExceptionHandler`, `display/StatusText`, status panels in `gui/` | None | [Dialogs and status bar](manual-checks.md#dialogs-and-status-bar) |
| `app/Platform`, `build.xml` | All use directories, not the JAR | [Development JAR](manual-checks.md#development-jar-and-native-files) |
| `extra/licenses/`, `extra/ffmpeg/` | `maintenance` | The encoder itself |
| `extra/angle/` | [Its own tests](../angle/README.md), `shaders`, `opengl` | |
| `release/` | None | [Release guide](../../release/README.md) |

Update this table in the same patch when production paths move, suites change, or coverage is added or removed.

## Graphics and WCS

```sh
python3 extra/test/run_tests.py shaders opengl fragments
```

A pass on one graphics backend does not establish behavior on another, nor in the interactive window.
Between them, `opengl` and `fragments` notice errors in every projection. [WCS checks](wcs/README.md) describes the coordinate
comparisons, and [the ANGLE guide](../angle/README.md) the comparison of old and new images.

## Finding weak tests

`--coverage` shows what the tests execute, not what they check. For that, reverse the conditions of a class one at a time,
and see which reversals the tests do not notice:

```sh
python3 extra/test/mutation/run_mutations.py source.RasterSource RasterSourceTest
```

Not every condition listed is a gap: some reversals only cost time or memory.
Both need JaCoCo, downloaded once to `tmp/jacoco`.

## Live services and benchmarks

Never part of a suite, because they depend on servers or take measurements:
[JPIP and Callisto](j2k/README.md), `python3 extra/test/event/check_hek_server.py`, [timelines](timelines/README.md) and
[FITS loading](uri/README.md).

## Maintaining tests

- A test is a class with a `main` method that throws on failure, in the package of the code it checks. Add it to
  `JAVA_TESTS` in [run_tests.py](run_tests.py), or to the function of its suite if it needs files or JVM options.
- The process ends as soon as `main` returns ([TestMain](TestMain.java)), whatever other threads still do.
- Tests run at the same time as others. Use the home and temporary directory given, and ports chosen by the system.
- Check behavior, with local fixtures and expected values from an independent source. Reverse a condition in the code to see the test fail.
- Do not keep tests of removed code.

`data/` holds the shared fixtures. The two `solo_L2_*.cdf` files come from the ESA Solar Orbiter Archive;
their expected values were read with cdflib. `spectrogram.jp2` is written by [make_spectrogram.py](j2k/make_spectrogram.py).
