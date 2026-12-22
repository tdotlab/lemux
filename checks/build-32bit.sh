#!/bin/bash
# Builds Lemux for 32-bit ARM phones, for trying the screens on one: our own 32-bit packages, trimmed
# like the arm64 ones, and a stand-in for Hermes that answers on the phone itself. Not a release:
# there is no 32-bit Hermes to put in it (docs/DECISIONS.md).
#   build-32bit.sh OUT.apk        with ABI=x86, the app's own native code is Intel and the rest stays ARM:
#                                 for the terminal, which ARM native code can't open on the emulator
set -euo pipefail
out=$(realpath -m "$1")
SRC=$(cd "$(dirname "$0")/.." && pwd)
set -a; . "$SRC/apk/lemux.env"; set +a
export WORK=${WORK:-$PWD/work} ARCH=arm ABI=${ABI:-armeabi-v7a}
mkdir -p "$WORK"
cd "$WORK"
export BOOTSTRAP=$PWD/bootstrap-arm.zip PREFIX_ZIP=$PWD/prefix.zip HERMES_DEB=$PWD/hermes-agent.deb
curl -fsSL --retry 4 -o in.zip "https://github.com/tdotlab/codex-logged-in-armv7/releases/download/$BOOTSTRAP_TAG/bootstrap-arm.zip"
echo "821b84b6358e6b13672799fd5fe71fe1801a4825d3bdece7cf9e4a055f57165e  in.zip" | sha256sum -c
python3 "$SRC/apk/rename-bootstrap.py" in.zip "$BOOTSTRAP" "$BOOTSTRAP_PKG" "$PKG"
python3 "$SRC/apk/fix-bootstrap.py" "$BOOTSTRAP" "/data/data/$PKG/files/usr" arm $DROP_PACKAGES
python3 "$SRC/apk/add-prefix.py" "$BOOTSTRAP" "$PKG" >/dev/null
rm -f in.zip prefix.zip
python3 "$SRC/apk/add-prefix.py" prefix.zip "$PKG" >/dev/null
bash "$SRC/checks/fake-deb.sh" "$HERMES_DEB" "$PKG" phone
RES=$SRC/$RES_DIR FRONT=$SRC/$FRONT_DIR bash "$SRC/apk/build-app.sh"
cp termux-app/app/build/outputs/apk/debug/*_"$ABI".apk "$out"
ls -l "$out"
sha256sum "$out"
