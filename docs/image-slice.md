# Image slices: TimeHeight and TimeLatitude

`ImageSlice`, in the package `timelines.image`, is one timeline row built from the image
layers. Its X axis is time and its gray level is the brightness of the image layers along
one line of each frame. Its mode chooses the line:

- TimeHeight samples a sector. Its Y axis is the height above Sun center in solar radii
  (Rsun). The sector is a position angle (PA), counted counterclockwise from solar north,
  and a full angular width, both saved with the state.
- TimeLatitude samples the central meridian of each frame's observer. Its Y axis is the
  heliographic latitude from −90° to 90°. It has no settings. Over a solar rotation the row
  is a synoptic map.

`ImageSlice` follows the image layers and draws the row, `Columns` keeps, shades and draws
the samples of one image layer, and the mode's sampling (`Sector` for TimeHeight, `Meridian`
for TimeLatitude) fixes the grid and samples each frame. Changing the mode starts every layer
again from its shown frame.

## Each displayed frame gives one column

A column holds one value per bin for one frame. A row makes a column when a layer displays a
frame, from the layers' time notification. A frame that the layer never displays has no
column.

When a layer samples its first frame, the row's sampling fixes the layer's grid of bins from
that frame's full-resolution geometry and metadata. Bin k stands for the value
start + (k + 0.5) × bin size. The grid stays until the layer loads new frames or the row is
turned off.

Both rows sample alike:

- Each point is interpolated bilinearly from its four nearest pixels. A point is skipped if
  any of its four pixels is outside the image or is zero. Zero marks masked pixels, such as
  the occulter.
- Each bin averages its remaining points. If no point remains, the value is missing.
- The values are the decoded pixels. 8-bit data is scaled to 0 to 1, and other data keeps
  its 16-bit float values. The decoder applies the layer's image filter and FITS settings
  first, so both change the columns. RGB images and surface maps give no columns.

The decoded resolution follows the zoom of the image view. A coarse decode has fewer points,
and neighboring bins draw on the same pixels. If the layer later displays the same frame at a
finer resolution, the finer column replaces the coarser one. A coarser decode never replaces
a finer column.

Turning a row off drops the columns and the grids. A change of a layer's filter or FITS
settings gives that layer new columns on the same grid, from the next frame it displays. A
change of the TimeHeight sector clears the columns of every layer and keeps the grids. Only
the frame on display is sampled again at once. The other frames get their columns back as
the movie plays.

## TimeHeight samples a sector

`Sector.grid` fixes the height grid:

- The grid starts at the larger of 1 Rsun and the inner occulter radius from the metadata.
  `FitsMetaData` reads `HV_ROCC_INNER` or uses a built-in value for LASCO C2 and C3 and for
  STEREO COR1 and COR2.
- If the largest circle around the Sun center that fits in the image reaches past the start,
  the grid ends at that circle. Otherwise the grid ends at the farthest image corner, as when
  the Sun center is off the image. The end never passes the outer radius from the metadata.
- One bin is one full-resolution pixel. If that gives more than 1024 bins, the grid has 1024
  wider bins.

`Sector.sample` places the points of each bin along the arc at the bin's height, from
PA − width / 2 to PA + width / 2, one pixel of the decoded image apart. Every bin gets at
least one point.

## TimeLatitude samples the central meridian

`Meridian.grid` fixes the latitude grid from −90° to 90°, one bin per full-resolution pixel
at disk center: π Rsun over the pixel size. If that gives more than 1024 bins, the grid has
1024 wider bins.

`Meridian.sample` places the points of each bin on the sphere of 1 Rsun, at the bin's
latitude, along a span of Carrington longitudes around the central meridian. They are one
pixel of the decoded image apart at disk center, so fewer toward the poles, and every bin
gets at least one point. Each point is seen from the frame's own observer, from its
metadata, not from the viewpoint the image was decoded for. It is projected onto the plane
of sky as the image view draws the image. Points on the far side are skipped.

The span holds the longitudes that pass the central meridian during the frame's interval in
its layer's frame list (see Drawing). The central meridian moves as the observer's
Carrington longitude changes. Before the frame it moves at the rate between the previous
frame and this one, after it at the rate between this frame and the next, each from the
frames' own observer longitudes. The first and last frames use the rate of their one
neighbor. A frame list of one frame samples only the meridian.

For an observer near Earth, the Carrington longitude at the meridian falls by about 13.2°
a day, so a column of a list at a 30-minute cadence spans about 0.27°. Other observers, such
as STEREO or Solar Orbiter, give their own rates. The longitude of the row falls with time,
and a rotation is about 27.3 days for an observer near Earth.

## Shading

Each layer shades its own columns:

1. TimeHeight only: for each bin, over the columns that have a value there, take the median
   m and the spread s, which is 1.4826 times the median absolute deviation from m. Replace
   each value v with (v − m) / (m + s). The denominator is never less than 1/255.
   TimeLatitude keeps the plain values.
2. Over all the layer's values, map the 1st percentile to black and the 99th percentile to
   white, linearly in between. Values outside that range clip to black or white.

Missing values stay missing. A new column starts a new computation on a background thread.
Until the computation finishes, the row draws the previous result.

### Why (v − m) / (m + s) for TimeHeight

Subtracting m removes the steady corona, so the usual brightness at each height becomes zero
and only changes remain. Dividing removes the steep fall of brightness with height. Without
it, the lowest heights would take all the contrast.

The denominator blends two familiar measures. Where the corona is bright and steady, m is
much larger than s, and the value is close to (v − m) / m, the relative change of a
base-ratio image. Where the median is near zero, as in background-subtracted data, s is
much larger than m, and the value is close to (v − m) / s, the distance from the median in
units of the spread. Dividing by m alone would amplify noise there.

The cost is that the unit changes with the regime. A gray level means a fraction of the usual
brightness in one place and a number of spreads in another, so gray levels compare well
along time at one height and less well across heights.

On the disk the brightness does not fall with latitude the way the corona falls with height,
and a synoptic map shows the brightness itself, so TimeLatitude keeps the plain values.

## Drawing draws each column over its interval

`ImageSlice.draw` builds the row at the screen's device resolution, so a Retina screen gets
twice the rows and columns:

- Each column stands for an interval of its layer's frame list: from halfway to the previous
  frame to halfway to the next one, at most the median spacing of the list on each side. With
  a single frame, that spacing is 60 s.
- Each pixel column spans a time range. Of the columns whose intervals overlap that range,
  the one nearest the middle of the range is drawn. Without one, the pixel column stays
  empty.
- Each pixel row shows the bin that contains the row's height or latitude.
- A missing value or a value outside the grid draws nothing, so the chart background shows.
- Layers draw in image layer order. Each layer covers the earlier ones where it has a value.
- When the Y axis resets, it spans the grids of all enabled layers.

Several consequences follow from the interval rule:

- A column's width on screen is its interval's share of the time axis.
- A frame of the list that was never shown leaves its interval empty, as when playback skips
  frames or a layer has more frames than the one the movie steps through.
- In a gap longer than two median spacings, each neighbor reaches one median spacing into
  the gap, and the middle stays empty.
- The first and last frames reach one median spacing outward.
- Neighboring columns are never blended. A change shows as a step at the halfway time.
- If one pixel column covers several columns, the pixel shows only the nearest. The others
  still count in the shading statistics. A frame never shown inside the pixel's range leaves
  no hole while a shown frame overlaps it.
- A column comes from one image, the frame's time in the layer's timeline. Exposure length
  plays no part. In TimeLatitude, the longitudes of the column's interval all come from that
  one image.

## Limits

- Only displayed frames have columns. After a change that clears the columns, play the
  movie through once to fill the row again. To fill a layer with more frames than the
  others, make it the layer the movie steps through.
- The percentiles, and for TimeHeight the median and the spread, come from the columns
  present. A new column can change the shade of every other column.
- The brightest 1% of values clip to white. One very bright event takes most of the gray
  range and compresses fainter features toward the background.
- If the image would need more than 1024 bins, the bins are wider than one pixel, and each
  bin samples only at its center. Pixels between two bin centers do not count.

TimeHeight:

- A CME that covers many frames at one height raises m there and looks weaker.
- The wedge on the image view is drawn in the plane of sky of the current viewpoint. Each
  layer is sampled in the plane of sky of its own observer. The wedge marks the sampled
  pixels only when the two match.

TimeLatitude:

- Layers combine by time, not by longitude. Layers from observers far apart show different
  longitudes at the same time, so one draws over the other at the wrong longitudes.
- Each point lies on the sphere of 1 Rsun. Emission above it, such as loops, maps to the
  wrong latitude and longitude, more so toward the limb.
- The pole tilted away from the observer is on the far side and stays missing beyond about
  90° minus the observer's latitude. Near both poles, few points along a strongly
  foreshortened limb carry the bin.
- The map follows the Carrington rotation. Features that rotate at another rate, such as
  those at high latitudes under differential rotation, drift in longitude over a rotation.
- The turn between two frames is taken the short way around. A gap of more than half a
  rotation, about 13.6 days near Earth, gives the wrong rate next to it.
