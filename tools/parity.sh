#!/bin/bash
# Rebuilds docs/PARITY.md from the registry. The test writes the measured file, this puts it in place.
cd "$(dirname "$0")/.." || exit 1
rm -f app/build/PARITY.md
tools/build.sh :app:testDebugUnitTest --tests '*ParityTest.parityDocumentIsCurrent' > /dev/null
[ -f app/build/PARITY.md ] || { echo "The test didn't run. See the build log"; exit 1; }
cp app/build/PARITY.md docs/PARITY.md && head -12 docs/PARITY.md
