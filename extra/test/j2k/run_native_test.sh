#!/bin/bash
# Build the bridge and replay JPIP responses generated from the RGB fixture.
set -euo pipefail
cd "$(dirname "$0")/../../.."
: "${ESAJPIP:=$PWD/../esajpip}"
: "${BUILD:=$PWD/tmp/j2k-native}"
cmake -S native/jpeg2000 -B "$BUILD" -DCMAKE_BUILD_TYPE=Release \
    -DESAJPIP="$ESAJPIP" -DESAJPIP_CLIENT_ONLY=OFF -DBUILD_TESTING=ON
cmake --build "$BUILD" --target jhvj2k test_client_source --parallel
options=(--response-writer "$BUILD/client/tests/client/test_client_source")
if [ -n "${KDU_VALIDATION_DIR:-}" ]; then options+=(--reference "$KDU_VALIDATION_DIR"); fi
if [ "$#" -gt 0 ]; then options+=(--images "$@"); fi
export JHV_NATIVE_TEST_TIMEOUT=${JHV_NATIVE_TEST_TIMEOUT:-600}
python3 extra/test/j2k/check_native_build.py "$BUILD" --esajpip "$ESAJPIP" "${options[@]}"
