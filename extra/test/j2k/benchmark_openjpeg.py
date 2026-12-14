"""Compare two local OpenJPEG bridges on the same sequence of JP2/JPX frames."""

import argparse
import ctypes as c
import hashlib
import os
from collections import defaultdict
from contextlib import ExitStack
from itertools import islice
from pathlib import Path
from statistics import median
from time import perf_counter_ns


class Frame(c.Structure):
    _fields_ = [
        ("stream", c.c_uint64), ("channels", c.c_int32), ("levels", c.c_int32),
        ("ready", c.c_int32), ("width", c.c_int32 * 33), ("height", c.c_int32 * 33),
        ("x", c.c_int32), ("y", c.c_int32),
    ]


def bridge(path):
    lib = c.CDLL(str(path.resolve()))
    ptr, integer, size, error = c.c_void_p, c.c_int, c.c_uint64, c.c_char_p
    for name, result, args in [
        ("open", ptr, [c.c_char_p, error]),
        ("close", None, [ptr]),
        ("frames", integer, [ptr, error]),
        ("frame", integer, [ptr, integer, c.POINTER(Frame), error]),
        ("begin_decode", ptr, [ptr, integer, integer, error]),
        ("decode", c.c_int64, [ptr, integer, integer, integer, integer, ptr, size, error]),
        ("end_decode", None, [ptr]),
    ]:
        function = getattr(lib, "jhv_j2k_" + name)
        function.restype, function.argtypes = result, args
    return lib


def frame_requests(lib, args, stack):
    error = c.create_string_buffer(256)
    frames = 0
    for path in args.images:
        source = lib.jhv_j2k_open(os.fsencode(path), error)
        if not source:
            raise RuntimeError(f"{path} {error.value!r}")
        stack.callback(lib.jhv_j2k_close, source)
        count = lib.jhv_j2k_frames(source, error)
        if count < 1:
            raise RuntimeError(f"{path} {error.value!r}")
        for index in range(count):
            frame = Frame()
            if lib.jhv_j2k_frame(source, index, c.byref(frame), error) < 0:
                raise RuntimeError(error.value)
            for level in args.levels:
                if not 0 <= level < frame.levels:
                    raise ValueError(f"{path} has no level {level}")
                width, height = frame.width[level], frame.height[level]
                if args.pan:
                    width, step = args.pan
                    if width > frame.width[level]:
                        raise ValueError("Crop exceeds level width")
                    starts = range(0, frame.width[level] - width + 1, step)
                else:
                    starts = [0]
                for x in starts:
                    yield path, source, index, level, x, width, height, width * height * frame.channels
            frames += 1
            if frames == args.frames:
                return


def requests(lib, args, stack):
    frames = frame_requests(lib, args, stack)
    if args.interleave == 1:
        yield from frames
        return
    # Without panning, each frame produces one request per level.
    levels = len(args.levels)
    while group := list(islice(frames, args.interleave * levels)):
        for i in range(levels):
            yield from group[i::levels]


def measure(lib, sequence, output, timings):
    error = c.create_string_buffer(256)
    reference = []
    for path, source, index, level, x, width, height, size in sequence:
        job = lib.jhv_j2k_begin_decode(source, index, level, error)
        if not job:
            raise RuntimeError(error.value)
        try:
            start = perf_counter_ns()
            written = lib.jhv_j2k_decode(job, x, 0, width, height, output, size, error)
            elapsed = perf_counter_ns() - start
            if written != size:
                raise RuntimeError(f"Expected {size} bytes, got {written} {error.value!r}")
            timings[path, level].append(elapsed / 1e6)
            digest = hashlib.sha256(memoryview(output)[:size]).digest()
            reference.append((path, index, level, x, width, height, size, digest))
        finally:
            lib.jhv_j2k_end_decode(job)
    return reference


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("baseline", type=Path)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("images", type=Path, nargs="+")
    parser.add_argument("--frames", type=int, default=16)
    parser.add_argument("--rounds", type=int, default=1, help="Additional rounds reuse decoder caches")
    parser.add_argument("--levels", nargs="+", type=int, default=[0], help="In decode order per frame")
    parser.add_argument("--interleave", type=int, default=1, metavar="N",
                        help="Decode each level across N consecutive frames before upgrading")
    parser.add_argument("--pan", nargs=2, type=int, metavar=("WIDTH", "STEP"), help="In level pixels")
    args = parser.parse_args()
    if min(args.rounds, args.frames, args.interleave, *(args.pan or [])) < 1:
        parser.error("Counts and crop dimensions must be positive")
    if args.interleave > 1 and (args.pan or len(args.levels) < 2):
        parser.error("Interleaving requires multiple levels and no pan")
    if len(set(args.levels)) != len(args.levels):
        parser.error("Give each level once")
    # Give both bridges a warm file cache even in a single paired round.
    for path in args.images:
        with path.open("rb") as stream:
            while stream.read(1024 * 1024):
                pass
    with ExitStack() as stack:
        builds = [bridge(path) for path in (args.baseline, args.candidate)]
        sequences = [list(requests(lib, args, stack)) for lib in builds]
        if len(sequences[0]) <= len(args.levels):
            parser.error("Use multiple frames or crops to avoid timing repeated cache hits")
        output = c.create_string_buffer(max(req[-1] for seq in sequences for req in seq))
        timings = [defaultdict(list) for _ in builds]
        for r in range(args.rounds):
            results = [measure(builds[i], sequences[i], output, timings[i])
                       for i in ((0, 1) if r % 2 == 0 else (1, 0))]
            if results[0] != results[1]:
                raise RuntimeError("Baseline and candidate produced different geometry or pixels")
        for (path, level), samples in timings[0].items():
            old, new = median(samples), median(timings[1][path, level])
            print(f"file={path} level={level} n={len(samples)} baseline_ms={old:.3f} "
                  f"candidate_ms={new:.3f} speedup={old/new:.3f}x")


if __name__ == "__main__":
    main()
