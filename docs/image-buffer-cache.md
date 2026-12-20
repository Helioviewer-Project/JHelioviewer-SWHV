# Image Buffer Cache

`ImageBufferCache` holds decoded solar images for every image layer. Each entry is a
`DecodedImage`: an `ImageBuffer` with native pixels and its `ImageGeometry`, including the
original image geometry. The [coordinate model](image-coordinates.md) connects metadata,
decoder grids, filtering and texture sampling. A cache hit during playback or scrubbing skips
decoding and filtering.

## Keys and budget

Each key implements `ImageBufferCache.Key` and names its owner. `FrameDecoder` makes one
key record for every source kind: the timeline's installation serial, the frame's index in
the timeline, the resolution level, the filter, the FITS processing parameters, and the
clip range. The last two are null for sources that have no use for them, so the key is as
narrow as the source needs. The owner is the installation serial. No `Source` object is in
a key, so cached pixels never keep a native client reachable.

The Guava cache has an 8 GiB byte budget, weighted by the native pixel storage. Eviction is
least-recently-used with one shared budget and no frequency-based admission. An image
larger than the budget cannot remain cached.

The budget covers cached pixels only. Images retained by a layer or by a pending delivery
stay allocated after eviction, and running decodes allocate outside the budget.

## Owners

Every `Frames` draws a serial at construction and reports it as the owner of its images.
Clearing a timeline's cache is one pass over the keys with that owner. `Frames.close()`
performs that pass, then closes the sources on a thread; a timeline over a thousand local
files still costs one scan. A processing change on a layer clears the same owner through
`Frames.clearCache()` before the layer decodes again.

A `Cleaner` registered on `Frames` runs the same two steps for a timeline dropped without
`close()`. Its action holds the serial and the sources and nothing else; sources hold their
listener weakly, so the action cannot reach the timeline it is meant to retire.

Replacing a layer's timeline resets the decoder to the new serial before the old timeline
is closed. A result that was decoding for the old serial is released on arrival instead of
cached or delivered.

## Reference ownership

`DecodedImage` has explicit reference ownership. The decoder creates it with one reference.
Once published, references are retained and released on the EDT only.

1. `LatestWorker` runs the decode off the EDT and posts the callback to the EDT. A repeated
   cache miss for the same key reuses the outstanding work with the latest callback,
   including its viewpoint. Different work can decode while earlier results await
   publication.
2. The callback in `FrameDecoder.redecode` releases a result whose timeline or processing
   settings have changed since the request. Otherwise it transfers the decoder's reference
   to the cache. A valid superseded result is cached without being delivered.
3. `ImageBufferCache.get` returns a borrowed image for the current EDT turn. Keeping it
   beyond that turn requires `retain()`.
4. `FrameDecoder.deliver` retains a reference for the queued delivery and releases it in
   `finally`, even when the layer has moved on before the delivery runs.
5. `ImageLayer` retains a reference for each occupied current, previous and base image
   slot. Replacing a slot releases its previous image. Detaching the layer clears all three.
6. Cache replacement, eviction and explicit invalidation post `release()` to the EDT, which
   preserves images borrowed earlier in the same turn.
7. The last `release()` frees the native pixels. Retaining or releasing an already released
   image throws `IllegalStateException`, with assertions disabled too.

CPU pixel cleanup needs no repaint. GL resource disposal still needs a render context and is
separate from pixel ownership. Each `GLStreamingTexture2D` remembers the last successfully
uploaded buffer by identity. The layer slots own the pixels. A failed transfer invalidates
that identity so the next render can retry. If the current image, required comparison,
detector mask or lookup table is unavailable, the layer skips that draw and preserves
the pixels underneath.

`ImageBuffer` also registers a `Cleaner` action on its direct buffer as a fallback for
unreachable allocations. Explicit release runs that action directly. Normal cache and layer
cleanup relies on reference ownership, not on garbage collection.

## Decode paths

The decoder computes the image region from the frame's metadata and the source's full
level, builds the filter, and calls `Source.decode(frame, level, filter, fits, clip)` on the
worker. Each source produces an `ImageBuffer`:

- `J2KSource` acquires the native decode job before allocating output pixels and writes an
  unfiltered gray or RGBA image straight into the final native buffer. Gray filtering reads
  that buffer into Java arrays and produces a half-float output; `WriteBuffer.finish(filter)`
  frees the input even when filtering fails. RGBA data bypasses gray filtering.
- `FITSSource` discovers image dimensions and plane counts before reconstructing the
  selected compressed header. Automatic selection prefers the first supported compressed
  image and falls back to the first supported image. Strided and single-tile reads use
  one CFITSIO call. Multi-tile reads keep the input mapped until all tile workers finish.
  Gzip input is inflated once into the file cache.
  Closing the source waits for the read and unmapping before deleting the staged file.
  The caller owns the native float pixels in a separate shared arena. Outside the source
  lock, `FITSData` converts those pixels directly into a `WriteBuffer`. The float arena
  closes before `finish` applies any filter and transfers ownership. Automatic clipping
  uses a strided grid. If it finds fewer than ten finite pixels, the source reads the
  full selected plane before the timeline computes its median ranges. A full plane
  needs only one finite pixel to contribute. The percentile array holds at most 262,144
  floats (1 MiB). Larger sets of finite pixels use deterministic reservoir sampling.
- Changing a layer's FITS selection replaces its timeline, including metadata,
  geometry, clipping and cache owner.
- `RasterSource` decodes PNG and JPEG images via `STBImage` into `Gray8`, `Gray16F` or
  premultiplied `RGBA32` `WriteBuffer`s (preserving 8-bit indexed PNG `PLTE` palettes as
  256-entry LUTs with raw `Gray8` indices), freeing its temporary native input and decoded
  buffers in `finally`.

An unfinished `WriteBuffer` frees its pixels on `close()`. After `finish()` the returned
image owns those pixels and closing the writer does not free them.

Radio spectrograms use a separate path: `J2KSource.decodeRegion` returns scalar heap bytes,
freeing its temporary native buffer in `finally`. `RadioData` caches those crops with soft
values and a byte budget. The displayed crop retains its scalar array. The chart renderer
uploads it to R8 textures and releases unused crops after a graph rebuild or context loss.
Colormap changes update the palette independently. Radio takes no part in `DecodedImage` ownership or
in `ImageBufferCache`.
