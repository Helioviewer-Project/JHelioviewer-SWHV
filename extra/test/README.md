# JHV tests

Run the routine offline regression suites from the repository root:

```sh
python3 extra/test/run_tests.py
```

Requires Python 3, JDK 25, and Ant on `PATH`. Native resources are read from
`lib/jhv/<platform>/`. FFmpeg binaries use Git LFS; run `git lfs pull` if they
were not downloaded during checkout. The runner compiles JHV first,
then runs maintenance, command/state, model, astronomy, JPIP, timeline, and event tests. Java tests use
temporary class and home directories, leaving normal JHV settings and caches
alone. JPIP and HAPI tests need permission to open loopback sockets. Model,
image-loading and event tests use bundled native libraries, but need no graphics
context.

Select suites when working on a particular area:

```sh
python3 extra/test/run_tests.py j2k timelines
python3 extra/test/run_tests.py --no-build model
```

`--no-build` skips the initial application build. The separate WCS metadata
validator still runs its own compile step. Each requested suite prints PASS or FAIL. The runner continues with other suites after a failure and exits
nonzero if any failed. Missing dependencies fail the selected suite rather than
silently skipping it. Some failure-path tests deliberately log exceptions.

## Suites

| Suite / directory | What it checks | Default run |
| --- | --- | --- |
| `maintenance` (`extra/licenses/`, `extra/ffmpeg/`) | License synchronization and FFmpeg update scripts, using mocked downloads and temporary files | Yes |
| `commands` | State/SAMP parameter parsing, UTC relative/SPICE time parsing, partial updates, warnings, playback validation, recording start/refusal behavior, viewport layout contracts and UI timer restart/cancellation | Yes |
| `sidebar` | End-to-end behavior through the real Layers pane and Inspector: the Timelines section appearing and disappearing, the Events overlay row, the default PFSS row, one selection across all sections showing its card in the Inspector, visibility checkboxes and the master clock leaving the selection alone, removal of the selected layer, Viewpoint mode changes and time synchronization, the time card and the request settings, session restore, timeline cards and preset bands, FITS Settings on a loaded layer, and saved recording formats | No |
| `model` | Model URI recognition, Assimp metadata, generated glTF loading, geometry, materials, layer metadata, and SunJSON parsing | Yes |
| `astronomy` | Position/state interpolation and coordinate conventions, UTC to ET against `deltet`, bundled star catalogue, apparent star directions against SOFA, barycentric state samples, and Location planet/star placement and solar-disk occultation against independent geometry, using the bundled SPICE kernels | Yes |
| `j2k` | Image ownership/cache, MGN and WOW filter pixels, worker requests, frame selection/loading, layer load completion, image request settings, disk cache failures, HTTP boundaries and JPIP socket cleanup | Yes |
| `timelines` | HAPI server configuration and catalog loading, partial failures and cancellation, timeline data, request coverage, cache, export, reference rasterization, TimeHeight and TimeLatitude | Yes |
| `event` | HEK fixture parsing, event database persistence, filtering, cache/download coordination, and SWEK configuration | Yes |
| `shaders` (`opengl/`) | GLSL syntax and program linking using `glslangValidator`, including both hardware and SwiftShader image-shader variants | No |
| `opengl` | Production ANGLE grids, image shaders, colored vertices and models, framebuffer readback, export geometry/state, and context destruction/recreation after injected loss | No |
| `uri` | Java CFITSIO pixel reads, subsets and cube planes against reference pixels, deferred NTF headers, mappings, gzip cleanup, malformed input, and detector mask orientation | No |
| `wcs` | FITS coordinate comparisons against Astropy, Java metadata, validator failure checks, and GLSL syntax | No |

`data/` holds shared FITS and model fixtures. `event/hek-events.json.gz` is the
captured HEK fixture for offline tests. Test classes retain their application
packages so they can exercise package-private code without widening its API.

`python3 extra/test/run_tests.py sidebar` requires a graphical desktop. It
constructs the production Swing sidebar and dispatches table and mode-selection
events without starting the main application or an OpenGL canvas. It uses the
Java module exports declared by the application JAR for the JIDE controls.
On Windows, the suite restores a native canvas displaced from nested Swing
panels without changing its logical bounds.
Live DPI changes still require an application-window check.
The sidebar and Inspector in `MainFrame` need an application-window
check for top alignment, the sidebar keeping one width, the Inspector
growing to its widest card with the canvas moving once, scrolling of the left
pane and the Inspector, and the Windows and Linux default fonts. The
transport row under the canvas needs one for the frame indicator and program
clock beside the time slider, and for its options popup, attached to the
options toggle and closed by Escape, a click outside or the toggle.

## Production areas to tests

Use this mapping to select checks for changed production code.
Production paths below are relative to `src/org/helioviewer/jhv/` unless stated
otherwise. Run a suite with `python3 extra/test/run_tests.py <suite>`, combining
suites when a change crosses areas. This is a guide to existing coverage, not a
claim that a suite validates every behavior in those files.

| Changed production area | Existing checks | Additional verification or limit |
| --- | --- | --- |
| Repository-root [build.xml](../../build.xml) (`jar`, `run`) | The Java suites use directory classpaths, so they bypass the development JAR manifest. | Run the [development JAR check](#development-jar-and-native-files) from outside the checkout to verify the manifest and PNG export. |
| `app/Platform`, `app/AppInit.loadSpice`, `opengl/angle/AngleLibraries`, `opengl/angle/MacAngleBridge` | `astronomy` loads SPICE, `uri` loads CFITSIO and `wcs` checks isolated and checkout WCSLIB resources. [check_native_build.py](j2k/check_native_build.py) loads the supplied OpenJPEG bridge from a staged resource directory. | Run the native checks on each affected platform. On Windows, [test DLLs and kernels together](#development-jar-and-native-files) in both the checkout and the installation. The default `j2k` suite does not load OpenJPEG. |
| `gui/LinuxUiScale`, `gui/UIGlobals` | [Linux desktop checks](#graphics-and-wcs) | Check startup scaling, control and toolbar text sizing, and live scale changes in a GNOME session. |
| `app/Message`, `gui/MessageHandler`, `app/JHVUncaughtExceptionHandler`, `app/CompletionNotifications` | No automated dialog coverage | Verify SPICE startup fatal error, uncaught exception Quit/Continue report, and recording/file Ready dialogs in GUI and headless modes. |
| `thread/UiTimer`, `time/CalendarModel`, `io/TimeParser` | `commands`: [UiTimerTest](commands/UiTimerTest.java) forces an in-flight scheduler tick across restart with a JDI breakpoint, checks the restarted one-shot delay, queued restart/stop and repeating-tick coalescing; [CalendarModelTest](commands/CalendarModelTest.java) checks UTC 3-level calendar grids under a non-UTC JVM timezone, Sunday-first and 6-row layouts, empty-cell rejection, month-end and leap-year clamping, drill-down, `quickMove` and `showToday`; [TimeParserTest](commands/TimeParserTest.java) checks strict UTC relative/natural-language parsing across positive and negative non-UTC JVM timezones, anchors, time-of-day, word/fractional/compound/compact offsets, weekdays, leap-year clamping, rounding, rejections, SPICE fallback and concurrent parsing | `UiTimerTest` uses a local debug JVM and controlled UI queue. Requires the JDK's `jdk.jdi` module and loopback debugging. Does not exercise toolkit event delivery or exhaust every interleaving. |
| `math/Vec3`, `display/Camera`, `display/ViewportMath` | `astronomy` and `commands` exercise coordinate and camera consumers; `opengl`: [EclipseRenderingTest](opengl/EclipseRenderingTest.java) and [ModelRenderingTest](opengl/ModelRenderingTest.java) exercise rotations of the shared basis vectors | These are consumer checks, not comprehensive vector arithmetic tests. Verify basis-vector coordinates, lengths and singleton identity directly when changing the axis constants. Interactive trackball and status-bar behavior need application checks. |
| `io/Directories` | `j2k`: [JPIPCacheManagerTest](j2k/JPIPCacheManagerTest.java) checks isolated cache placement and initialization, including the Windows path branch selected on the host JVM; `event` and `commands` exercise directory consumers | These suites do not cover every directory path, the home snapshot after initialization, Windows fallback directories, or actual Windows filesystem behavior. Verify those directly when changing path resolution. |
| `io/DataSources`, `io/DataSourcesParser`, `gui/dialog/DataSourcesTree`, `gui/dialog/ImageDialog` | `sidebar`: [DataSourcesTest](sidebar/DataSourcesTest.java) checks input flattening, natural order, name normalization, empty datasets, defaults, registration on successful delivery, parser failure isolation, tree leaves, server-scoped selection, tooltips, catalog replacement, and dialog default selection and interval updates | Local fixtures only. Live catalogs and image-dialog activation need application checks. |
| `source/RasterSource`, `image/ImageBuffer*`, `image/DecodedImage`, `layers/FrameDecoder`, `layers/Frames`, viewport assignment in `layers/ImageLayer` and `layers/ImageLayers`, `time/TimeMap`, `thread/LatestWorker` | `j2k`: [TimeMapTest](j2k/TimeMapTest.java) covers indexed access, strict/inclusive time lookup, duplicate replacement and clear/rebuild; [ImageBufferCacheTest](j2k/ImageBufferCacheTest.java) covers premultiplied RGBA decoding, reference ownership, eviction, distinct-source closure off the EDT and keyed worker requests; [RasterSourceTest](j2k/RasterSourceTest.java) covers 8/16-bit grayscale, `tRNS`, RGB/RGBA premultiplication, 8-bit indexed PNGs (full and padded short palettes, all scanline filters, multi-`IDAT` and Adam7 interlacing), sub-8-bit palettes, PNG `tEXt`/`iTXt`/`zTXt` priority and JPEG `COM` metadata, and invalid/corrupt streams; [FramesTest](j2k/FramesTest.java) covers selection, shared time navigation, stale delivery, arrivals, completion invalidation and UI notification on resolution changes, coalescing of download notifications and sampling, plus registered image viewport assignment across enablement, six-view overflow, mode changes, reorder and removal, and explicit assignment for unregistered images | Native JPEG 2000 decode coverage needs the native checks below. Rendering/processing changes also need `opengl`. |
| `image/FilterMGN`, `image/FilterWOW` | `j2k`: [FilterMGNTest](j2k/FilterMGNTest.java) compares MGN pixels with directly evaluated box sums, for partial column blocks and images smaller than the box radius; [FilterWOWTest](j2k/FilterWOWTest.java) compares the noise median with a sort and WOW pixels with a directly evaluated transform | `FramesTest` checks RHEF sample positions, not other RHEF pixels. |
| `app/state/Load`, `layers/ImageLayerLoader`, `layers/ImageLayer`, `layers/Layers`, `image/ImageProcessingSettings`, `io/ImageRequestSettings` | `j2k`: [FramesLoadTest](uri/FramesLoadTest.java), [LayerLoadTest](uri/LayerLoadTest.java), [ImageRequestSettingsTest](j2k/ImageRequestSettingsTest.java), which also checks the placeholder movie per sampling kind under the 10000-frame ceiling and range listeners notified only on a range change | These loader tests live under `uri/` but run in `j2k`. `uri`: [FITSSeriesTest](uri/FITSSeriesTest.java) checks direct FITS selection reloads, busy/unchanged-selection no-ops, failed-selection retention, new-source reset and active playback resynchronization. `opengl`: [ImageRenderingTest.layerPose](opengl/ImageRenderingTest.java) covers actual layer pose selection, rendering and picking with independent geometry in all modes and mixed source types. Loader inputs are local; remote service behavior is separate. |
| `source/jpip/`, `source/J2KReader`, `io/NetClientRemote`, `io/ProxySettings` | `j2k`: [JPIPCacheManagerTest](j2k/JPIPCacheManagerTest.java), [HTTPStreamTest](j2k/HTTPStreamTest.java), [JPIPSocketTest](j2k/JPIPSocketTest.java), [J2KReaderTest](j2k/J2KReaderTest.java) | `JPIPCacheManagerTest` covers directory locking and failed initialization, legacy cache cleanup, level filtering and finer replacement, empty payloads and Unicode keys, corrupt/truncated/CRC32C header-and-payload bit-flip and key-mismatch rejection, 7-day expiry and lazy mtime refresh, sweep and automatic cap eviction, orphan temp cleanup, interrupted reads/stores, clear/close coordination, reopen persistence and concurrent access; it does not test physical Windows rename/lock behavior, cross-process locking or real 8 GiB workloads. Loopback checks cover encoded and Unicode request paths, direct connections, HTTP/SOCKS proxies, exclusions, failover/failure reports, socket options and cleanup after read timeout or 407 refusal, stored/system credentials, origin-authentication refusal and explicit CONNECT restrictions. Offline coverage uses HTTP and plain JPIP; it does not exercise JPIPS/TLS. Offline `J2KReaderTest` checks resolution selection, continuation and retries without opening a JPEG 2000 source. Real retrieval/decode requires the opt-in live runner. |
| `source/J2KSource`, `source/J2KNative` bridge loading and decoding, `timelines/radio/RadioJ2KData`, repository-root `native/jpeg2000/` and `extra/jpeg2000/` | [check_native_build.py](j2k/check_native_build.py) runs [J2KNativeTest](j2k/J2KNativeTest.java) with the supplied bridge in a staged resource directory. It checks loading on first use and interleaved upgrades after reopening both sources using esajpip fixtures. The OpenJPEG workflow checks exact crops on six targets. With `--reference DIR`, [KakaduReference.java](j2k/KakaduReference.java) also compares pixels and geometry in a separate JVM. [benchmark_openjpeg.py](j2k/benchmark_openjpeg.py) checks matching output and times two local bridges on supplied frames, immediate or interleaved resolution upgrades, or pans. | Use the independent comparison when changing header inspection, channel selection or geometry. Geometry coverage includes local tile COD/COC overrides, multiple tiles and tile-parts, and decoding every advertised level. Follow the [native build/validation guide](../jpeg2000/README.md) on each affected platform. `python3 extra/test/j2k/run_j2k_tests.py --live` adds `FrameDecoderTest` and `CallistoTest` with exact overlap checks for both pan directions, contained windows and full refreshes. Use `--callisto /path/to/day.jp2` to run the crop checks offline, including single-column moves and returning to the start of a day. The default offline run only compiles these classes. |
| `layers/selector/FITSSettings`, HDU metadata in `source/FITSSource.Image`, clipping modes in `image/ImageProcessingSettings`, `gui/component/Buttons` | `sidebar`: [SidebarTest](sidebar/SidebarTest.java) loads a FITS fixture into a layer in the real Layers pane and checks that Asinh and Range change its processing settings, that HDU and plane changes reload it, and that a failed reload restores the previous selection. | Live operating-system input needs application checks. |
| `source/FITSData` (clipping and display conversion), `math/MathUtils.asinh`, `source/FITSSource`, `source/FITSReader`, `metadata/XMLMetaDataContainer`, `metadata/MetaDataXml`, `metadata/DetectorMask`, `native/fits/` | `uri`: [FITSReaderTest](uri/FITSReaderTest.java) checks native float pixels against references after the input file is unmapped, BZERO/BSCALE and BLANK conversion, finite-only clipping, sparse cube planes missed or undersampled by the grid, all-NaN and tiny images, repeatable sampling of large planes, infinity preservation and full-white display, strided and single-tile reads, tile-aligned cube reads, mixed compressed and uncompressed HDU selection, display formats and clipping precedence, Gamma/Asinh/Log curves and faint PUNCH and WISPR intensities at Asinh step 12, deferred headers, input paths, gzip and error cleanup, CCOR2 null-aware clipping, rejection of spatially coupled cubes, and the packaged detector mask; `uri` also checks source HDU/plane selection, metadata and bounds, and [FITSSeriesTest](uri/FITSSeriesTest.java) checks selection, timestamps and calibration across files with FITS D exponents and digit-leading keywords, including XML export, `HIERARCH DATE_D$AVG` and `DATE$OBS` lookup; `j2k` exercises local FITS frame loading | Uses committed fixtures. [Fixture generation](uri/generate_fits_fixtures.py) writes released-CFITSIO references once and compares them with Astropy. [Candidate Java checks](uri/check_fits_reader.py) exclude bundled readers and stale classes. Run the [native checks](../cfitsio/README.md) after adapter changes, `wcs` for metadata interpretation, and `opengl` for displayed pixel/geometry changes. |
| `source/J2KSource` XML headers, `metadata/MetaData`, `metadata/MetaDataXml`, `metadata/XMLMetaDataContainer`, `metadata/WcsInterpreter`, `metadata/LascoWcs`, `metadata/FitsMetaData`, `wcs/` (`WcsSolution` owns WCSLIB, `ObserverGeometry` handles observer rays), `native/wcs/`, `lib/jhv/glsl/image*.frag` (shared declarations/color, geometry and mode shaders) | `wcs`: [validation runner](wcs/run_jhv_wcs_hpc_validation_suite.py), including [WcsLibraryTest](wcs/WcsLibraryTest.java) with isolated unpacked native resources and Java metadata comparisons with checkout resources; `opengl`: [ImageRenderingTest](opengl/ImageRenderingTest.java), [GridRenderingTest](opengl/GridRenderingTest.java); `shaders`: GLSL syntax/linking | Independent analytic geometry, shared plain-image WCS ownership and tracing-viewpoint selection, FITS-to-buffer conversion, lowercase d exponents in JP2 XML, SolarSoft `_D$` and bare `$` lookup, preservation of keyword spelling, nested HIERARCH names and literal XML content, legacy CEA row scales with missing or Sine Latitude units, synoptic latitude coverage and PC/CD precedence, effective PV families, inverse domains, coefficient rejection, concurrent ownership, adjusted native frames and isolated resource-directory loading. The WCS adapter exposes named projection axes, coefficients and pole directions; the WebGL runner verifies named std140 member offsets and both 192-byte image records, including projection matrices and per-image PV coefficients. Electron TAN case batches cover all five map modes. Full-fragment checks upload image records packed by the production Java binder, including binder-composed projection scales, direct Orthographic TAN sampling, observer/surface rays with time correction and enhancement on/off, mixed direct-ray/sphere sampling in difference mode, and aligned Ortho/HPC comparisons with formal-TAN controls and precise source sampling across the nominal limb. Java checks also cover directed ray scaling/reversal, both warped-view picking paths, and mixed Orthographic surface/observer comparisons with distinct rotations, coefficients and decoded grids in both image orders. Native builds use CMake and the same compiler/platform baselines as FITS and JPIP. Run these geometry checks against the candidate library after build changes; instructions are in [WCSLIB](../wcs/README.md). |
| `opengl/`, `layers/grid/`, `display/`, `layers/Layer`, `layers/AbstractLayer`, `layers/ImageLayer` uploads/miniview/viewport assignment and `layers/ImageLayers` fitting | `commands`: [DisplayLayoutTest](commands/DisplayLayoutTest.java) checks the six-viewport limit, supported layout counts, nonoverlapping canvas coverage, AWT/GL bounds and unsupported-count fallback; [ViewpointBehaviorTest](commands/ViewpointBehaviorTest.java) checks tracking freeze and explicit refresh, unchanged tracking-mode no-ops, reset strategy evaluation, and logical versus explicit display positions. `shaders` and `opengl`: image/grid/model/colored-vertex rendering ([ColoredVertexRenderingTest](opengl/ColoredVertexRenderingTest.java) covers opaque and translucent-only line and instanced point-quad batches, offscreen point clipping, non-zero instance offsets, large points, SWEK icon transparent-pixel discard, body depth occlusion, projected HPC rear-side occultation with cross-group icon indexing, Latitudinal arc icon/hover suppression and failed-upload retry, `BufVertex`/`DirectBufVertex` opacity tracking, shallow/hard joins, zero-length vertices and disconnected gaps), [GLGrabRenderingTest](opengl/GLGrabRenderingTest.java), [ContextRecoveryTest](opengl/ContextRecoveryTest.java) | `ImageRenderingTest.failedUpload()` checks that oversized current, comparison and LUT textures leave the background visible, a rejected pixel transfer can be retried, and later frames render normally; `runningDifferenceReuse()` checks forward and backward running-difference texture swaps without re-uploading resident frames and comparison-coordinate detector mask rejection. `layerScales()` checks actual HPC/warp scales, surface/observer one-to-one zoom and the rendered apparent limb against independent tangent geometry. `layerFit()` checks public Orthographic zoom-fit/reset, mixed-layer heights and fitted surface pixels against sphere geometry. Context recovery injects loss into a pbuffer renderer and explicitly recreates it, checking ANGLE's first-vertex convention on each context. The Windows `sidebar` test checks native canvas position restoration through [WindowsCanvasTest](sidebar/WindowsCanvasTest.java). Offscreen tests do not exercise `AngleCanvas`'s automatic recovery or native window lifecycle. Verify affected platforms and GUI resize/show/hide and live display-scaling changes. |
| `annotation/`, `input/InteractionAnnotate`, `display/ProjectedView`, `layers/ConnectionLayer` | `opengl`: [AnnotationRenderingTest](opengl/AnnotationRenderingTest.java) checks pointer-driven creation of all annotation types through shared press handling, immediate non-draggable Cross completion, draft and committed colors, incomplete and cleared gestures, invalid surface picks, exclusion of pending annotations from saved sessions, rendering after restoration, partial saved annotations including FOV zoom refusal, flat centered Line and FOV center/outline rendering across all projected modes, and skipping 3D SunJSON in projected modes | Rendering checks for Cross, Loop, and connectivity also cover finite-distance occlusion, tangent points, hidden strip breaks, seams and whole-surface Latitudinal behavior against independent geometry. Interactive toolbar selection and completed FOV zoom need application checks. |
| `opengl/SdfTextRenderer`, `opengl/GLText`, `lib/jhv/sdf/`, `extra/font/` | `opengl` runs [SdfTextRenderingTest](opengl/SdfTextRenderingTest.java), [GridRenderingTest](opengl/GridRenderingTest.java), and [ViewpointObjectNamesTest](opengl/ViewpointObjectNamesTest.java) | The text test checks mipmap-aligned atlas slots and their padding, glyph coverage for `AIA & HMI`, widths and both draw paths for all glyph pairs, missing-glyph fallback, supplementary code points, framebuffer equality with independently positioned glyphs, and 2× HiDPI top-edge hover clamping in `GLText.drawTextFloat`. The grid and viewpoint tests render production labels, including small crowded labels. Run `extra/font/generate-atlas.sh` with `SDF_ATLAS_GEN` pointing to `msdf-atlas-gen` and `SDF_ATLAS_PYTHON` pointing to a Python with Pillow. |
| `opengl/model/`, `layers/ModelLayer`, model detection in `io/DataUri` | `model`: [ModelDataUriTest](model/ModelDataUriTest.java), [AssimpMetaDataTest](model/AssimpMetaDataTest.java), [AssimpModelLoaderTest](model/AssimpModelLoaderTest.java); `opengl`: [ModelRenderingTest](opengl/ModelRenderingTest.java) (including zero-length lit normal fallback and oversized model texture rejection) | Loader/metadata assertions do not replace rendered-output checks. |
| `layers/connect/SunJSON`, `layers/connect/LoadSunJSON`, `layers/connect/SunJSONTypes` | `model`: [SunJSONTest](model/SunJSONTest.java) | Verifies exact `DirectBufVertex` output for `line`/`point`/`ellipse`, optional top-level `name`, BOM/escapes/UTF-8 validation, arbitrary key order, scientific notation, random decimal exactness, required fields/empty colors/clamping, per-geometry error isolation, parallel order preservation, duplicate keys, and malformed-JSON rejection; does not exercise live network loading or OpenGL rendering. |
| `opengl/GLChart`, `ChartAtlas`, `ChartFont`, `lib/jhv/fonts/`, `GLTimeline`, `GLRenderTarget`, `GLGrab`, `movie/ExportMovie`, `movie/ExportWriter`, `lib/jhv/glsl/chart.*`, `timelines/ChartGraphics`, `timelines/Rect`, `timelines/TimeTicks` | `shaders` checks the chart program. `opengl` runs [TimelineRenderingTest](opengl/TimelineRenderingTest.java) on ANGLE for mixed ordinary and extreme traces, fractional clip edges, linear, logarithmic and mixed-sign fitted bars, isolated samples, fitted minima and final-timestamp vertical runs on screen and in downscaled captures, logarithmic warning limits, diagonal pan and export, measured axis titles, hit testing (including right-axis and disjoint bottom-plot boundaries, plus movie-line scrubbing to the right endpoint) and rendered hover highlights across resize, deferred projection during layout, one-minute strip selections, R8 glyph tinting over premultiplied RGBA icons across an icon atlas refill, FreeType and HarfBuzz label rendering from 1× to 2× in 0.25× increments (tick spacing, tabular digits, astronomical Sun, combining marks, rotation, bold, outlines and icons), glyph and halo dimensions with unequal horizontal and vertical scales, radio palettes, clip-aware radio sub-crop culling, per-crop eviction and tile-release crop cleanup, half-float slice rounding, clipping and gaps, tiled scrolling, retained tiles during stacking, resize and export with pending band projections, overlays, immediate edits, coalesced background updates, playback wakes, context recreation and scrolled 2× RGB capture with a moving line. [MovieCaptureTest](opengl/MovieCaptureTest.java) checks uniform timeline scaling and scene split preservation, compares consecutive mapped frames against independent scene and chart captures, checks file cleanup and verifies a PNG pixel encoded by the bundled FFmpeg. [GLGrabRenderingTest](opengl/GLGrabRenderingTest.java) checks scene projection and RGB row order. `timelines` uses [ReferenceChart](timelines/ReferenceChart.java) as a CPU reference for layer and coordinate tests. | Check the encoded movie and live high-DPI presentation on each platform. |
| `gui/AngleCanvas`, `opengl/angle/AngleRenderer`, `opengl/angle/MacAngleBridge`, `native/macos/jhv_metal_host.m`, `gui/AwtInputAdapter`, `gui/MainFrame`, `gui/PlotControls`, `gui/UIGlobals`, `timelines/TimelineChart`, `timelines/IntervalStrip` | `sidebar` runs [TimelineCanvasTest](sidebar/TimelineCanvasTest.java) on a real Swing surface for fractional wheel input, focus-loss cursor reset, drag capture across canvas exits, scene-to-plot cursor handoff, retained scene reuse and release on hide, viewport changes, maximize, collapse while hovering Maximize and teardown. | Run the [macOS Metal host test](#macos-metal-host) for changes to the bridge or native host. Check mouse labels, scrolling, focus and monitor scale changes interactively. |
| `timelines/`, `timelines/band/`, `time/RequestCache` | `timelines`: [HapiCatalogTest](timelines/HapiCatalogTest.java) and [TimelineDataTest](timelines/TimelineDataTest.java), including fixed-delay and radial propagation, retained and repeated delays, row notifications, hidden layers and stacked axis targeting, request reuse, coverage, refreshing and replacing recent and future data, band restoration, data export/import, Movie interval following of the movie range, future intervals, moves and zooming at the time limits, Maximum interval, nonempty minute-cache runs, missing-chunk separation, coarse-value retention across blank writes and independence from arrival order, edge-crossing segments and gaps in full and minute caches, nearest-minute readout across chunk boundaries, empty-view graph clearing, asynchronous pan completion with a superseding download, immediate color edits, chart painting, and independent line-equation and crop-invariance checks at integer/fractional scales and translations, including reversals and gaps in a single column, multicolor transitions and extreme-zoom coordinate limits | Verify mouse interaction, chart show/hide/re-attach behavior, display scales and recorded chart output for relevant UI changes. The opt-in [rendering benchmark](timelines/run_rendering_benchmark.py) checks the rendered cache, device resolution, stroke width and exact placement, multicolor runs and gaps, and resize, and measures pan/zoom and movie export. Use the explicit benchmarks below for performance claims. |
| `timelines/image/ImageSlice`, `timelines/image/Columns`, `timelines/image/Sector`, ImageSlice hooks in `layers/Layers`, `layers/ImageLayers`, `timelines/Timelines` and `timelines/TimelineChart` | `timelines`: [ImageSliceTest](timelines/ImageSliceTest.java) checks, on synthetic images, the TimeHeight mode: the height grid, the position-angle convention, sector averaging, off-center sheared sampling, masked pixels, sharper-image replacement, new columns on a filter change, background shading with gray order and clipping, each frame's interval in its list, empty intervals for frames never shown and pixels drawn where a shown frame overlaps them, layer order and hiding, the height-zoom rule, device-resolution drawing, fitted top-row coverage and fractional-scale edge coverage, the Shift and Alt mark gestures, ending a line, and clicks left to the chart, label placement at 1x and 2x, no sampling while Timelines is hidden, with the row kept on; for the TimeLatitude mode and `timelines/image/Meridian`, the pole-to-pole grid, central-meridian sampling at B0 0 and ±7° with the far side left empty, sampling from the frame's observer rather than the decode viewpoint, an uneven longitude span, plain-value shading, and the longitudes from the observer's turn in Carrington longitude at two cadences, two rates, across ±180°, at the ends and into a gap | Synthetic images only. Real data, the wedge in the image view, `timelines/gui/ImageSliceOptions`, `gui/component/PositionAngleKnob`, the mouse readout in `timelines/TimelineLabelPainter`, the Shift release and focus loss ending a line in `gui/PlotControls`, and live mouse input need application checks. |
| `event/`, `layers/SWEKLayer`, `layers/swek/`, `timelines/EventTimelineLayer`, `io/JSONUtils`, `lib/jhv/settings/SWEK.json` | `event`: [runner](event/run_event_tests.py) executes HEK parsing and geometry fallback, compressed JSON event payloads, database, cache, filter-request, integration and SWEK layer tests; [EventDatabaseTest](event/EventDatabaseTest.java) checks repeated page storage and deduplication, and that periods loaded within two weeks are never saved as loaded, also not later; [SWEKLayerTest](event/SWEKLayerTest.java) checks full-resolution headless event icons without FlatLaf, immediate Events toggles and coalesced cache notifications, hover transitions across and within timeline events, the default canvas layer starting enabled, restored layer/timeline ownership, a restore turning the old canvas layer off before the restored one on, and an enabled default canvas after a restore without SWEK; [EventCacheTest](event/EventCacheTest.java) checks session-owned highlighting during regrouping and supplier removal, including notification order and detached detail groups; [EventRefreshTest](event/EventRefreshTest.java) checks that events reported after a period was loaded appear with the hourly refresh, or with the daily one if they are older, that these ask only for the time since the previous such refresh and the two or 14 days before it, reach suppliers that are switched off and restart running downloads, even with all threads busy, so that older replies neither hide new events nor undo revised ones, and that views into the future ask once and only until a day after the last refresh; [SWEKIntegrationTest](event/SWEKIntegrationTest.java) checks first-seen catalog group order and supplier order within each group; `sidebar`: [SWEKIconTest](sidebar/SWEKIconTest.java) checks Swing tree and description icons against independently decoded pixels, fractional placement, transform restoration, and reuse of the OpenGL pixels across scale changes, [SidebarTest](sidebar/SidebarTest.java) checks Events as an Overlays row whose checkbox turns event drawing on and off everywhere and grays its card, the card's Images, Timelines and Icons checkboxes and event tree, and the card following a restored Events layer; `opengl`: [ColoredVertexRenderingTest](opengl/ColoredVertexRenderingTest.java) checks icon transparency/depth occlusion, HPC occultation and hover picking, cross-group icon indexing, Latitudinal arc suppression and failed-upload retry | Live HEK availability is a separate probe. Interactive event selection and overlay appearance need GUI verification when affected. Information-dialog changes need summary-to-detail, pane expansion, and disposal checks. |
| `layers/PfssLayer`, `layers/pfss/` | `sidebar`: [SidebarTest](sidebar/SidebarTest.java) checks the default PFSS row in Models, its card, its card clearing on deselection, and the row kept after a restore without PFSS | The shared cache, list/data completion, and PFSS FITS decoding need separate checks. |
| `astronomy/Stars`, `astronomy/SpaceObject`, `astronomy/Spice`, `astronomy/CSPICE`, `astronomy/SpiceException`, `astronomy/PositionResponse`, `astronomy/PositionLoad`, `layers/viewpoint/ViewpointSky` and Location dispatch in `layers/ViewpointLayer`, `opengl/GLSLEclipseShader`, `opengl/GLSLPoint`, `lib/jhv/glsl/eclipse.frag`, `lib/jhv/data/stars.bin` | `astronomy`: [PositionResponseTest](astronomy/PositionResponseTest.java) checks requested-interval mapping, padded coverage, short-response rejection, linear position/velocity interpolation, cubic Hermite state positions, off-grid Earth/Moon/Sun/Venus reference cases, including CSC orbit 751 worst-error and lunar-ingress intervals, spherical conventions and JSON units; [PositionLoadTest](astronomy/PositionLoadTest.java) checks position/state request endpoints, fractional intervals, the 60-second default and strict point limits; [SpiceTest](astronomy/SpiceTest.java) loads the built-in kernels without initializing a cache and checks local position/state endpoint and multi-chunk boundary coverage, corrected velocities against position finite differences, scalar/batch error and cancellation recovery, the return of every batch context after errors and after cancellation while holding or waiting for one, their bit-identical results to the scalar context, batches before and a second kernel load after startup, concurrent 8-thread platform and virtual thread `libspicectx` FFM access, and `Spice.milli2et` against `deltet` hourly 1960-2060 and around every leap second; [StarsTest](astronomy/StarsTest.java) checks the catalogue, `Stars.apparent` against `jauApcs` + `jauAtciq` and local state ranges against `spkezr`; [LocationProjectionTest](astronomy/LocationProjectionTest.java) checks `ViewpointSky.Projection` against eqs. (3), (6) of Skokić on Carrington LT+S directions, occultation, and the solar pole constant against the `SOLO_IAU_SUN_2009` frame; `opengl`: [EclipseRenderingTest](opengl/EclipseRenderingTest.java) checks foreground-only eclipse drawing, background Moon planet markers and solar hiding, limb crossing, drag rotation, silhouette agreement with the production Orthographic TAN and HPC image shaders for a matching observer without differential rotation, the PROBA-2 observation epoch, shared apparent Sun/planet state loading at the existing cadence, cancellation of pending sky requests and catalogue loading when Stars/Planets are disabled, star and planet marker sizes at the export scale, stars before planets and back-to-front marker/disk overlap, nearby-body limbs with centers crossing 90 degrees from the Sun, HPC Moon/Earth silhouettes and map clipping, per-viewport angular star/planet placement, zoom beyond map bounds, hover through InputController preserved across differently sized captures, hover registration and clearing across mode changes and disable, colors, clearing and context recreation | Local fixtures and SPICE only; live position-server requests and image registration are not exercised. Disks use spherical solid-body radii, without atmospheric extinction or oblateness. Drawing, hover and the Stars/Planets checkboxes need GUI verification. Regenerate the catalogue with `extra/stars/update_stars.py`. |
| `layers/viewpoint/ViewpointOrbitTrail` | `astronomy`: [ViewpointOrbitTrailTest](astronomy/ViewpointOrbitTrailTest.java) checks that trail compaction keeps corners, preserves curved interpolation, and keeps the marker aligned after remapped playback and backward seeks. | Uses local position and state fixtures. |
| `layers/ViewpointLayer`, `layers/viewpoint/ViewpointOrbitGeometry`, `layers/viewpoint/ViewpointObjectNames`, `layers/TimestampLayer` | `opengl`: [ViewpointObjectNamesTest](opengl/ViewpointObjectNamesTest.java) checks persistent Heliosphere names, the reference ring in Relative mode and with the spiral, alignment under relative longitude, rotation and pan, stable size across zoom, names on small markers at wide zoom, both backgrounds, crowded names, partially and fully clipped markers, and first-draw updates, backward seeks, and playback range boundaries in both longitude modes. Offscreen checks cover screen text sizing at 1× and 2× and through a resize, On screen capture sizing, DPI-independent fixed exports, multiview text sizing, single-line fitting in a narrow view, and bottom timestamp descender clearance and inset. | Uses local position fixtures and blank images for multiview. Live monitor switching and encoded movie output need separate checks. |
| `movie/`, `app/Completion`, `app/state/`, `io/samp/`, direct playback and camera calls in Swing controls | `commands`: [CommandStateTest](commands/CommandStateTest.java) checks state/SAMP parsing, warnings, partial updates, configured export formats and fallback, recording start/refusal, failure cleanup during startup and pending capture, state-restore completion, restoration of a remote 3D model and recording failure payloads; `j2k`: [ImageRequestSettingsTest](j2k/ImageRequestSettingsTest.java) checks that `Player` notifies range listeners only when the movie range changes; `opengl` checks capture/readback and export view-state restoration; `timelines` checks band serialization/restoration and chart painting | These are partial checks. SAMP URL normalization and dispatch need focused adapter checks. The listed suites do not provide an end-to-end SAMP, whole-session restoration or encoded-movie regression. Frame cleanup on encode failure/shutdown and scaled timeline pixels need focused checks. Exercise the changed command/state/recording flow, including completion/failure and output. |
| `layers/selector/`, `layers/filters/`, download progress in `io/DownloadLayer`, `layers/GridLayer`, `gui/component/TableValue`, `gui/component/SliderValueLabel`, `gui/component/JHVSlider`, `gui/component/WheelSupport`, `layers/selector/SamplingPanel`, `io/SamplingModel`, `io/TimeSelector`, `gui/time/TimeSelectorPanel`, `gui/time/CalendarPicker`, `gui/MenuBar`, `gui/MoviePanel`, `gui/dialog/ImageDialog`, `gui/dialog/SettingsDialog`, `timelines/gui/DrawControllerOptions`, `timelines/TimelineZoom`, `timelines/gui/TimelinePanel`, `timelines/gui/TimelinesGUI`, `timelines/Timelines`, `MainFrame.toggleTimelines` in `gui/MainFrame`, `timelines/gui/TimelineTableModel`, `timelines/gui/TimelineOptions`, `timelines/TimelineLayers`, `timelines/gui/RadioOptions`, `gui/component/LUTComboBox`, `layers/selector/LayersSection`, `layers/swek/swing/SWEKSwingUI`, `layers/swek/swing/SWEKLayerOptions`, `layers/swek/swing/SWEKTreePane`, `layers/viewpoint/ViewpointLayerOptions`, `layers/viewpoint/ViewpointLayerOptionsExpert`, `layers/viewpoint/SpaceObjectContainer`, `layers/viewpoint/SpaceObjectElement`, restoration and viewpoint lifecycle in `layers/Layers` | `sidebar`: [SidebarTest](sidebar/SidebarTest.java) checks the band delay after preset selection and drives the real Layers pane and Inspector: the Images, Overlays and Models sections, the time rows and the Viewpoint options at the top of the sidebar, the Timelines section appearing and disappearing, the Events overlay row, the default PFSS row in Models and its card, one selected row across all sections with its card in the Inspector and none for no selection, a row click that leaves the master alone, a click on the right edge of a row without a remove button selecting it in Overlays and Timelines, the master clock changing the master without changing the selection (and appearing muted on hover for non-master rows), visibility checkboxes that keep the selection and gray or restore the card, reorder and removal of the selected layer moving the card and promoting the master, layer names reaching the remove column, the image local icon below it and clicks on that icon leaving the image in place, More Adjustments shared by image layers, the Inspector header visibility checkbox and current-section layer switcher menu (including switching back to a plain label for a single row, clearing items on close, and updating across Images, Overlays, Models and Timelines), selection changes leaving the camera alone, Viewpoint mode transitions with the Location target, the Heliosphere highlight, Spiral enablement across mode changes and restores, the time card following and editing the request settings, the passive Timelines heading, preset band replacement, band and radio cards, the swatch click and removal of the selected timeline layer, the Events card with its Images, Timelines and Icons checkboxes and event tree, including after a restore, the Image Options time range and frame count updating when a local image loads, FITS Settings changing a loaded layer's scaling, clipping, HDU and plane with recovery from a failed reload, fractional movie-time synchronization of the viewpoint options, and saved video format retention across recording modes; `opengl`: [GridRenderingTest](opengl/GridRenderingTest.java) renders grids with zero/full label opacity across map modes and display scales; `commands`: [ViewpointBehaviorTest](commands/ViewpointBehaviorTest.java) checks session restoration without a saved Viewpoint interval, camera transforms, Spiral and Stars/Planets persistence, defaults, bounds, detached viewpoint listeners, and the checked box following the movie and the unchecked box the requested interval, live and on activation | The sidebar suite needs a desktop but no graphics context. Verify themes, header and selection colors, hover, borders, typography, control placement, scrolling of the left pane and the Inspector, the View menu's Hide/Show Sidebar and Hide/Show Inspector items with their shortcuts, the pane widths, Image Options heading and readout alignment and the time range with `10000 frames` at the default Inspector width, the section `+` buttons and the Timelines row selection and the Zoom, Stack and Lock movie options under Predefined plots, the two-line image rows, the master clock and hover cue, drag reordering of two-line rows and the local icon and busy indicator below the remove glyph in Images and Models, and starting and cancelling a remote download from its image row, the Inspector toggle at the right end of the toolbar in both text modes and its View menu item and shortcut, the Rotate 90°, Projection and Annotation dropdowns at 800 × 600 in both text modes (opening with the mouse or keyboard, closing with Escape, an outside click or another click on the button), the card headers with the mode text, the Reload All Layers row, and the Inspector header checkbox and dropdown popup (opening with the mouse or keyboard, closing with Escape, an outside click or another click on the header), the movie options popup attached to the options toggle and closed by Escape, a click outside or the toggle, its placement above the toggle as the toggle moves, and editing its spinner and combo boxes, event supplier checkboxes and Filter buttons in the Events Inspector options, the Connection buttons, the Color box tooltip and its open list and the tree height under the Overlays list, View ▸ Hide/Show Timelines removing and restoring the plot and the Timelines section and disabling and enabling the File menu's timeline items, and the setting kept across restarts, collapse/maximize and canvas restoration, calendar navigation across month ends and leap years, proxy credential editing and saving, image dataset add/replace dialogs and catalog-driven default intervals, image-request interval edits and updates from shared settings, the timeline layer cards when switching or removing rows, timeline interactions and canvas behavior in the application. Location drawing also needs the astronomy/rendering checks above. No suite runs with Timelines hidden: the fetch checks in `Band`, `RadioData` and `EventTimelineLayer` and the single fetch on Show need an application check. |
| Data menu in `gui/MenuBar`, cut-out action in `gui/Actions` | No automated Data menu coverage | Check that Data follows Movie, the refresh label follows the current state, the cut-out action opens the prefilled request page in a browser, and the SAMP item follows the startup setting. |
| `gui/dialog/BaseDialog`, `gui/component/FormPanel`, `gui/dialog/AboutDialog`, `gui/dialog/TextDialog`, `gui/dialog/LogDialog`, `gui/dialog/MetaDataDialog`, `metadata/MetaDataXml`, `timelines/gui/TimelineDialog` | No automated dialog layout coverage | Open each dialog in the application and check the shared margins, label alignment in Settings and the catalog dialogs, and Copy Log. |
| `gui/dialog/CatalogDialog`, `gui/dialog/SoarDialog`, `gui/dialog/PunchDialog`, `gui/dialog/SynopticDialog`, `io/catalog/`, `io/SoarClient`, `io/PunchClient`, `io/SynopticClient` | No automated archive-dialog coverage | Verify the delayed search after query edits, overlapping searches and late results, PUNCH level/product changes with responses arriving out of order, CAM/first-product selection and one coverage request after product installation, empty product lists, coverage defaults versus manually edited time ranges, and Add/Cancel. Remote archive availability is separate. |
| `display/StatusText`, `gui/` (`PositionStatusPanel`, `FramerateStatusPanel`, `ViewpointStatusPanel`) | No automated status-bar coverage | Verify pointer coordinate, solar-distance, zoom, viewpoint, and framerate readouts across map modes in the application. |
| Repository-root `native/fits/`, `extra/cfitsio/`, `extra/wcs/`, `.github/workflows/build-native-libraries.yml` | Build each target, then run its `check_build.py OUTPUT --platform TARGET`. FITS checks independent reference pixels, subsets, bands, concurrency and native errors. WCS runs fresh candidate-only `WcsLibraryTest` geometry and ownership checks. | The shared workflow runs both libraries on six platforms, including Windows ARM64. Native FITS validation uses Python. Both libraries have candidate-only Java binding checks on JDK 25 with the platform LWJGL core library. The FITS workflow runs `uri/check_fits_reader.py`. |
| Repository-root `extra/licenses/`, `extra/ffmpeg/` | `maintenance`: license sync tests (including checking the live repository tree for out-of-sync notices, dead mappings, and orphaned supplemental files) and FFmpeg updater unit tests, including rejection of a release missing the Linux or Windows ARM64 archive | Downloads are mocked. These checks do not run an installed FFmpeg encoder. ANGLE updates have their own [validation workflow](../angle/README.md). |
| Repository-root `release/` | No automated packaging coverage | Run the unsigned build in [release/README.md](../../release/README.md). Check that `classes/jhv/kernels/` contains the built-ins outside the JAR, that FFmpeg is executable on Unix and that only macOS ships `classes/jhv/macos-*/libjhvmetalhost.dylib`. Launch from another working directory and export a movie. Verify the JBR and native libraries match each target, including LWJGL and SQLite in `classes/natives-linux-*.jar` and `classes/natives-windows.jar`. On Windows ARM64, test installation, launch, an in-place ARM64 upgrade, and uninstall. Verify that `updates.xml` gives Windows x64 and ARM64 separate media IDs. On Linux, start `bin/JHelioviewer` from each archive, including through a symlink. |
| Repository-root `extra/angle/` | [ANGLE updater tests](../angle/README.md#install-after-validation) check artifact checksums, image comparison tolerance, and installation and rollback for both existing libraries and a new architecture | The [ANGLE update workflow](../angle/README.md#stage-and-compare) validates the actual artifacts and compares rendering on the host. |

The execution lists in [run_tests.py](run_tests.py) and its delegated runners are
authoritative for what a command runs. Update this table in the same patch when
production paths move, suites change, or coverage is added/removed. Inspect test
assertions before treating a mapped suite as evidence for a particular change.

For `native/jpeg2000/CMakeLists.txt`, `extra/jpeg2000/build_openjpeg.py` and
`.github/workflows/build-openjpeg-natives.yml`, run `actionlint` on the workflow,
build on each affected platform, then run `check_native_build.py` as described in
the [test guide](j2k/README.md#native-validation). The builder checks architecture
and the macOS, glibc or Windows subsystem baseline. On macOS and Linux it also checks
that the release library is stripped and exports exactly the functions declared
in `native/jpeg2000/jhv_j2k.h`. Run the Java check on Windows to verify DLL loading.
For local builds, `bash extra/test/j2k/run_native_test.sh` exercises the bridge
and JPIP replay in one CMake build directory.
For `extra/jpeg2000/prepare_natives.py`, check staging all six platforms,
an explicit subset and rejection of missing or mismatched records before any writes.

## Development JAR and native files

1. Run `ant` in the checkout. Check that the manifest of `JHelioviewer.jar`
   lists `lib/` in `Class-Path` and that the JAR contains no
   `kernels/` entries.
2. Change to a directory outside the checkout and run
   `java --enable-native-access=ALL-UNNAMED -jar "/absolute/path/to/JHelioviewer.jar"`.
   Confirm SPICE initializes and the scene renders. Use **Screenshot** and
   open the PNG produced by the bundled FFmpeg.
3. On Windows, use checkout and installation paths containing spaces and
   non-ASCII characters, such as `JHV café`. Repeat the startup and export
   checks with the installed `bin\JHelioviewer.exe`. Keep the built-in kernels
   under `lib/jhv/kernels/` in development and `classes/jhv/kernels/` in the
   installation. Check the [active cache directory](../../src/org/helioviewer/jhv/io/Directories.java)
   before and after each run. Neither run should create new `lib*` or `data*`
   directories there. On Windows the cache is normally under
   `%TEMP%\JHelioviewer-SWHV\Cache`.

SPICE counts the full kernel path in UTF-8 bytes, including the filename.
To check the limit, use a fresh test profile and vary the parent directory
so the longest built-in path is 255 bytes, then 256. Repeat with a non-ASCII
directory name. Expect startup to succeed at 255 and report
`SPICE(FILENAMETOOLONG)` at 256. The same limit applies to user kernels.

## macOS Metal host

On a macOS desktop, run [MacMetalHostTest](sidebar/MacMetalHostTest.java)
with OpenJDK or JBR SDK 25 or later. The test uses the same nested AppKit
wait as native menu callbacks. Swing must create and scale the Metal host
before AppKit returns. The test fails if the callback takes over 20 seconds.
Only the test needs reflective access to the macOS AWT scheduler.

```sh
ant
awt=java.desktop/sun.lwawt.macosx=ALL-UNNAMED
javac --add-exports="$awt" -cp "$PWD/JHelioviewer.jar" -d tmp/metal-test extra/test/sidebar/MacMetalHostTest.java
java --add-opens="$awt" --enable-native-access=ALL-UNNAMED \
    -cp "tmp/metal-test:$PWD/JHelioviewer.jar" org.helioviewer.jhv.opengl.MacMetalHostTest
```

For release checks, launch each DMG's app from a fresh profile and confirm
that the Metal context initializes without an AWT invocation timeout.

## Graphics and WCS

```sh
python3 extra/test/run_tests.py shaders opengl
python3 extra/test/run_tests.py wcs
```

`shaders` needs `glslangValidator` on `PATH`. `opengl` needs a supported
JHV native platform and a working ANGLE graphics backend. It renders offscreen
but still exercises the graphics driver. A pass on one backend does not establish
behavior on every platform or verify the interactive GUI.

On Linux, also exercise the canvas on X11 and under XWayland with
`WAYLAND_DISPLAY` set. With a build of ANGLE that supports both display systems,
the canvas must create its surface using X11 and keep rendering after a resize.
For startup scaling, check JHV under XWayland with `GDK_SCALE=2`, no X resource
`Xft.dpi`, and no desktop base scale. Compare the Swing controls, canvas and
logical screen bounds with an explicit 2× JVM override. Check a session with a
valid `Xft.dpi` X resource as well.

`wcs` needs NumPy, Astropy, Pillow, and `glslangValidator`. Use a Python environment
containing these dependencies. Its detailed runner
supports named subsets and optional Electron/WebGL checks:

```sh
python3 extra/test/wcs/run_jhv_wcs_hpc_validation_suite.py --list
python3 extra/test/wcs/run_jhv_wcs_hpc_validation_suite.py --only java_metadata
python3 extra/test/wcs/run_jhv_wcs_hpc_validation_suite.py --include-electron
```

Set `JHV_ELECTRON` to the Electron executable for GPU validation. See the
[WCSLIB guide](../wcs/README.md) for the native dependency and focused checks.
The full production-fragment cases run separately on both backends:

```sh
python3 extra/test/wcs/test_wcs_rendering.py --backend default
python3 extra/test/wcs/test_wcs_rendering.py --backend swiftshader
```

Java, the syntax validator and the Electron harness concatenate `imageCommon.frag`,
`imageGeometry.frag` and the mode fragment in that order, without separators.

`ImageRenderingTest` checks actual layer bindings, rendering and picking, HPC/warp scales,
one-to-one zoom and Orthographic fit/reset against independent geometry. It covers observer and
surface images, mixed comparisons, decoded grids, masks, slits and image processing.
It checks the actual image settings and GPU output for PA-centered wedges: 360°
keeps every direction, narrower widths keep the chosen wedge, and 0° keeps none.
Regressions cover surface-map texture lookup with rotated display-frame masks, and wide-field HPC rays
on both sides of 90°,
including infinite/finite outer radii, sector direction, square cut-off, enhancement disabled
at and beyond the Sun-plane horizon, and difference mode.
`WcsLibraryTest` checks native geometry, affine scales at fractional and large reference pixels, domains,
parameters and ownership. `WcsInterpreterTest` checks the
[captured instrument fixtures](data/wcs-instruments/README.md), metadata conventions and parsed sector masks.
It also checks the Helioviewer LASCO header fixup (`metadata/LascoWcs`): plain TAN up to one
millisecond before the 2011-05-05T00:00Z cutoff and ZPN from it, and star offsets after it below 0.6 px
(median) and 1 px (90th percentile), from catalog stars matched in rolled and unrolled C2 and C3 frames. [generate_lasco_stars.py](wcs/generate_lasco_stars.py) wrote
`data/lasco_stars.json` from the decoded JP2 frames and the SOHO position service.

Full-fragment checks cover native frames, surface geometry, depth and Orthographic TAN Orthographic
sampling. Coordinate diagnostics reuse the production geometry helpers. The differential-rotation check validates rates against the published magnetic model at 0°, 30°, 60° and 90° latitude. Local cases also check finite-distance source horizons, differential rotation across the limb,
and both image slots. Direct Ortho/HPC comparisons include an independent formal-TAN control. Use
`--ortho-hpc-only` for that subset and `--output-dir` to retain coordinate buffers and
`ortho-hpc-comparison.json`. Trigonometry probes check the selected hardware/SwiftShader helper
and independent controls with a maximum error of `2e-7`; raw SwiftShader intrinsics are diagnostic.

ANGLE updates and old/new image comparisons are documented in
[the ANGLE updater guide](../angle/README.md).

## Live services and benchmarks

These remain explicit and are never part of the default run:

```sh
python3 extra/test/j2k/run_j2k_tests.py --live
python3 extra/test/event/check_hek_server.py
python3 extra/test/timelines/run_timelines_tests.py --benchmark
python3 extra/test/timelines/run_timelines_tests.py --hapi-benchmark /path/to/capture
python3 extra/test/timelines/run_rendering_benchmark.py --output /path/to/new-run --scale 2
python3 extra/test/timelines/run_rendering_benchmark.py --output /path/to/playback --scale 2 --playback
```

The [JPIP guide](j2k/README.md) describes the ROB retrieval, movie, disk-cache,
and Callisto decoding checks. The HEK probe checks live records and pagination.
Live failures can reflect service availability or changed server data.

To capture timeline data for repeatable offline benchmarks:

```sh
python3 extra/test/timelines/run_timelines_tests.py \
  --capture-stix /path/to/new-capture \
  --start 2026-09-01T00:00:00Z --end 2026-09-08T00:00:00Z
```

Capture into a new directory outside the repository. Replay writes plot images
there. Benchmarks report elapsed time and allocations, not CPU time or
whole-application memory usage.

The timeline raster regressions define aliased band traces on the nearest device-pixel
grid. They evaluate the line equation with rational arithmetic, accept either
nearest pixel at an exact halfway tie, and check endpoints, joins, colors and gaps.
Clipped output must equal the full trace masked by the viewport at pixel centers.

The timeline rendering benchmark uses an ANGLE pbuffer and the production GL
chart renderer. It exercises five synthetic bands with reduced, full-resolution
and multicolor samples, overlay and stacked layouts, and pan/zoom sequences.
Outside playback, graph preparation runs synchronously. Each run times submission and GPU
completion with `glFinish`. The PNG readback is outside that interval. These
figures exclude window swaps and live downloads.

Run each device scale in a separate JVM with `--scale 1` or `--scale 2`.
`--workload` selects one fixture. Each output directory must be new and contains
logs, an isolated JHV home, source snapshots and the exact Java command.

`--playback` runs 120 frames at 60 Hz per case on the AWT event thread.
Two decoded buffers from the same Solar Orbiter FITS file alternate to exercise
texture upload. The scene keeps the same size when drawn directly with the chart hidden,
when retained with a moving movie line, and with a data notification every frame. The last two
cases activate the chart and its display timer. The default uses five
full-resolution bands. This measures rendering with prepared data and
excludes decoding, network activity and window swaps.

The median and 95th percentile include frame delivery to the layer, scene
rendering, composition and GPU completion. `late` counts missed frame deadlines
including UI dispatch. `rebuilds` counts chart revisions and `extra` counts
chart-only presentations during playback. Paused horizontal pan, diagonal pan and zoom timings end at
the first completed presentation after all five workers have replaced the
previous traces. This includes asynchronous projection of cached samples.

The default benchmark writes PNG frames. Its export times include rendering to
the capture target on a revision change, a full readback per frame and RGB conversion with the moving line.
At 2x the runner also writes 60-frame timeline-only movies through the production
writer and bundled FFmpeg. Capture time includes writing RGB pixels directly
into each mapped region of the raw file. FFmpeg encoding is timed separately.
These export figures exclude playback scheduling and scene capture.
`--ffmpeg` can override the bundled encoder path.

## Maintaining tests

Add checks to the relevant suite and ensure its runner actually executes them.
Prefer behavioral assertions with local fixtures over network-dependent tests.
Keep live probes and benchmarks opt-in. Do not retain tests of removed APIs or
historical implementations as compatibility scaffolding.

The COCONUT conversion example lives in
[`extra/examples/create_coconut_scene.py`](../examples/create_coconut_scene.py).
It generates an example asset and is not a regression test.

Maintenance tests live with their tools: [licenses](../licenses/README.md) and
[FFmpeg](../ffmpeg/README.md). The `maintenance` suite runs both.

## FITS loading and compression

The [URI/FITS guide](uri/README.md) covers the Java reader checks and FITS loading
benchmark. Reference pixels come from CFITSIO and Astropy.

```sh
python3 extra/test/run_tests.py uri
extra/test/uri/run-benchmark.sh --mode Buffer /path/to/fits/files
```

The `uri` suite uses committed fixtures and requires no external nom-tam checkout.
Loading benchmarks require explicit input files and remain outside the regression run.
