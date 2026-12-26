# Timeline rendering benchmark

The regression tests run with `python3 extra/test/run_tests.py timelines`. The benchmark runs after `ant compile`:

```sh
python3 extra/test/timelines/run_rendering_benchmark.py --output /path/to/new-run --scale 2
python3 extra/test/timelines/run_rendering_benchmark.py --output /path/to/playback --scale 2 --playback
```

It uses an ANGLE pbuffer and the production GL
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
