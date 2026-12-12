#!/bin/sh
# The same checks as .github/workflows/ci.yml, on your machine.
set -eu
cd "$(dirname "$0")/.."
python3 -I scripts/licence_headers.py self-test
python3 -I scripts/licence_headers.py check
python3 -I scripts/third_party.py self-test
python3 -I scripts/third_party.py check
./gradlew :app:checkNoticeVersions test :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
echo "CI checks passed."
