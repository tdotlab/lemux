#!/bin/bash
# Turns a clean termux-app checkout into Lemux's source, before the package rename.
#   apply.sh FRONTEND TERMUX_APP
set -euo pipefail
front=$(cd "$1" && pwd)
cd "$2"
python3 "$front/patch-termux.py" .
python3 "$front/patch-manifest.py" app/src/main/AndroidManifest.xml
mkdir -p app/src/main/assets app/src/test/java
cp -r "$front/java/." app/src/main/java/
cp -r "$front/res/." app/src/main/res/
cp -r "$front/assets/." app/src/main/assets/
# JVM smoke tests (Robolectric); they only run when a test task is asked for.
cp -r "$front/test/java/." app/src/test/java/
