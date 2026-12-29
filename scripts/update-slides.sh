#!/usr/bin/env bash
# Replaces the slide framework bundled in the desktop app with a build of the WriteopiaSlides repository:
#   (in WriteopiaSlides) pnpm build
#   scripts/update-slides.sh <path to WriteopiaSlides>
# Never edit the copy by hand: a test compares it with the checksums written here.
set -euo pipefail

SLIDES="${1:?usage: scripts/update-slides.sh <path to WriteopiaSlides>}"
TARGET="$(cd "$(dirname "$0")/.." && pwd)/application/core/local_presentations/src/jvmMain/resources/writeopia-slides"

for file in index.html slides.js slides.css standalone.html catalog.json; do
  cp "$SLIDES/dist/$file" "$TARGET/$file"
done
cp "$SLIDES/LICENSE" "$TARGET/LICENSE"
cd "$TARGET"
shasum -a 256 index.html slides.js slides.css standalone.html catalog.json LICENSE > checksums.txt
echo "Bundled WriteopiaSlides $(sed -n 's/.*"frameworkVersion": "\(.*\)".*/\1/p' catalog.json)"
