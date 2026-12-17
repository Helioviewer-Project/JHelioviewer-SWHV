#!/bin/sh
set -eu

SDF_ATLAS_GEN=${SDF_ATLAS_GEN:-$HOME/git/jhv-msdf-atlas-gen-build/bin/msdf-atlas-gen}
SDF_ATLAS_PYTHON=${SDF_ATLAS_PYTHON:-python3}
atlas_tmp=$(mktemp -d)
trap 'rm -rf "$atlas_tmp"' EXIT

"$SDF_ATLAS_GEN" \
    -font resources/fonts/DejaVuSansCondensed.ttf \
    -charset resources/sdf/charset \
    -type sdf \
    -format png \
    -size 128 \
    -pxrange 4 \
    -pxpadding 12 \
    -outerpxpadding 12 \
    -angle 3.0 \
    -coloringstrategy simple \
    -imageout "$atlas_tmp/atlas-128.png" \
    -json "$atlas_tmp/atlas-128.json" \
    -threads 0

"$SDF_ATLAS_PYTHON" extra/font/align-atlas.py "$atlas_tmp"
mv "$atlas_tmp/atlas-128.png" "$atlas_tmp/atlas-128.json" resources/sdf/
