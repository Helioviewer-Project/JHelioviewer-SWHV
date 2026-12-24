# WCS and image projection checks

| Command | What it compares | Time |
| --- | --- | --- |
| `run_tests.py wcs` | The Java WCS adapter with analytic geometry and captured instrument headers | 1 s |
| `run_tests.py wcs-metadata` | The metadata that Java reads from about 40 headers with a separate Python implementation | 2 s |
| `run_tests.py fragments` | The production shaders with Astropy and independent geometry, in Electron | 7 s |
| `run_tests.py wcs-reference` | That Python implementation with Astropy | 15 s |

`wcs-reference` never runs production code apart from the metadata comparison. Run it after changing
`validate_jhv_wcs_against_astropy.py`, on which the other two depend. Deliberate errors in the shaders go unnoticed there;
`opengl` and `fragments` find them.

The last three need NumPy, Astropy and Pillow. `fragments` also needs Electron, at the path derived from
[angle.json](../../angle/angle.json) or in `JHV_ELECTRON`. The detailed runner supports named subsets and further Electron cases,
and the production-fragment cases run separately on each backend:

```sh
python3 extra/test/wcs/run_jhv_wcs_hpc_validation_suite.py --list
python3 extra/test/wcs/run_jhv_wcs_hpc_validation_suite.py --include-electron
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
[captured instrument fixtures](../data/wcs-instruments/README.md), metadata conventions and parsed sector masks.
It also checks the Helioviewer LASCO header fixup (`metadata/LascoWcs`): plain TAN up to one
millisecond before the 2011-05-05T00:00Z cutoff and ZPN from it, and star offsets after it below 0.6 px
(median) and 1 px (90th percentile), from catalog stars matched in rolled and unrolled C2 and C3 frames. [generate_lasco_stars.py](generate_lasco_stars.py) wrote
`data/lasco_stars.json` from the decoded JP2 frames and the SOHO position service.

Full-fragment checks cover native frames, surface geometry, depth and Orthographic TAN Orthographic
sampling. Coordinate diagnostics reuse the production geometry helpers. The differential-rotation check validates rates against the published magnetic model at 0°, 30°, 60° and 90° latitude. Local cases also check finite-distance source horizons, differential rotation across the limb,
and both image slots. Direct Ortho/HPC comparisons include an independent formal-TAN control. Use
`--ortho-hpc-only` for that subset and `--output-dir` to retain coordinate buffers and
`ortho-hpc-comparison.json`. Trigonometry probes check the selected hardware/SwiftShader helper
and independent controls with a maximum error of `2e-7`; raw SwiftShader intrinsics are diagnostic.
