#!/bin/bash
# Build the OpenJPEG bridge for this host into $BUILD.
set -eu
cd "$(dirname "$0")/../.."
root=$PWD
: "${ESAJPIP:=$root/../esajpip}"
: "${BUILD:=$root/tmp/j2k-native}"
options=()
case "$(uname -s)" in
    Darwin) suffix=dylib; options+=(-DCMAKE_OSX_DEPLOYMENT_TARGET=13.0) ;;
    Linux) suffix=so ;;
    *) echo "Unsupported host: build native/jpeg2000 with CMake." >&2; exit 1 ;;
esac
cmake -S native/jpeg2000 -B "$BUILD/jhvj2k_opj" -DCMAKE_BUILD_TYPE=Release \
    -DESAJPIP="$ESAJPIP" -DBUILD_TESTING="${BUILD_TESTING:-OFF}" -DESAJPIP_CLIENT_ONLY="${ESAJPIP_CLIENT_ONLY:-ON}" \
    "${options[@]}"
cmake --build "$BUILD/jhvj2k_opj" --target jhvj2k --parallel
cp "$BUILD/jhvj2k_opj/libjhvj2k_opj.$suffix" "$BUILD/"
echo "$BUILD/libjhvj2k_opj.$suffix"
