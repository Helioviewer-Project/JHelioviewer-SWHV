# Manual checks

What the suites cannot decide, for changes in these areas. The [test guide](README.md) says which suites to run first.

## Sidebar, Inspector and menus

- Layout: top alignment of the sidebar and Inspector, one sidebar width, the Inspector growing to its widest card with the canvas moving once,
  scrolling of both, and the Windows and Linux default fonts.
- Appearance: themes, header and selection colors, hover, borders, control placement, Image Options heading and readout alignment, and the
  time range with `10000 frames` at the default Inspector width.
- Rows: the section `+` buttons, two-line image rows and their drag reordering, local icon and busy indicator, the master clock and hover cue,
  the Reload All Layers row, and starting and cancelling a remote download.
- Popups (Rotate 90°, Projection and Annotation at 800 × 600 in both text modes, the Inspector header, the movie options): opening with
  mouse and keyboard; closing with Escape, an outside click and another click on the button. The movie options stay above their toggle, and their fields can be edited.
- View menu: Hide/Show Sidebar, Inspector and Timelines with their shortcuts, the toolbar toggle of the Inspector, the File menu's timeline items,
  and the setting kept across restarts. No suite runs with Timelines hidden: `Band`, `RadioData` and `EventTimelineLayer` must not fetch, and Show fetches once.
- Cards: event supplier checkboxes and Filter buttons, Connection buttons, the Color box tooltip and list, the Overlays tree height, and timeline
  cards when rows are switched or removed.
- Data menu: Data follows Movie, the refresh label follows the state, the cut-out action opens the prefilled request page, and the SAMP item follows the startup setting.
- The transport row: frame indicator and program clock beside the time slider.

## Dialogs and status bar

- Margins and label alignment in Settings, About, Log, Metadata and the catalog dialogs, and Copy Log.
- Image dataset add and replace, default intervals from the catalog, and interval edits shared between dialogs. Calendar navigation across month ends. Proxy credentials.
- SPICE startup error, uncaught exception Quit/Continue report, and recording and file Ready dialogs, in GUI and headless modes.
- Event information: summary to detail, pane expansion and disposal.
- Coordinate, solar-distance, zoom, viewpoint and frame rate readouts across map modes.

## Canvas, timelines and recording

- Resize, show and hide, live display-scale changes, mouse labels and scrolling, and automatic recovery of `AngleCanvas`, on each affected platform.
- Annotations, event icons, Stars and Planets: drawing, hover and selection with the mouse.
- Timelines: mouse interaction, maximize, collapse and re-attach, display scales, and recorded output.
- TimeHeight with real data: the wedge in the image view, `ImageSliceOptions`, `PositionAngleKnob`, the mouse readout, and Shift release and focus loss ending a line.
- Recording: play the encoded movie on each platform.
- State: save and restore a whole session.

## Linux desktop

Check startup scaling, control and toolbar text sizing, and live scale changes in a GNOME session.

On Linux, also exercise the canvas on X11 and under XWayland with
`WAYLAND_DISPLAY` set. With a build of ANGLE that supports both display systems,
the canvas must create its surface using X11 and keep rendering after a resize.
For startup scaling, check JHV under XWayland with `GDK_SCALE=2`, no X resource
`Xft.dpi`, and no desktop base scale. Compare the Swing controls, canvas and
logical screen bounds with an explicit 2× JVM override. Check a session with a
valid `Xft.dpi` X resource as well.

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
