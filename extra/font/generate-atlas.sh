#!/bin/sh
set -eu

SDF_ATLAS_GEN=${SDF_ATLAS_GEN:-$HOME/git/jhv-msdf-atlas-gen-build/bin/msdf-atlas-gen}

# Keep the atlas dimensions divisible by 16 for the first four mipmap reductions.
"$SDF_ATLAS_GEN" \
    -font extra/font/DejaVuSansCondensed.ttf \
    -charset resources/sdf/charset \
    -type sdf \
    -format png \
    -dimensions 1184 1184 \
    -size 128 \
    -pxrange 4 \
    -pxpadding 12 \
    -outerpxpadding 12 \
    -angle 3.0 \
    -coloringstrategy simple \
    -imageout resources/sdf/atlas-128.png \
    -json resources/sdf/atlas-128.json \
    -threads 0
