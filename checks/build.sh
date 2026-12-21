#!/bin/bash
# Builds an x86_64 Lemux for an emulator: this checkout's app over Termux's own bootstrap (ours is
# arm64 only) and a stand-in for Hermes.
#   build.sh OUT.apk        with SRC=<another checkout> to build that one instead
set -euo pipefail
out=$(realpath -m "$1")
here=$(cd "$(dirname "$0")" && pwd)
SRC=${SRC:-$here/..}
SRC=$(cd "$SRC" && pwd)
set -a; . "$SRC/apk/lemux.env"; set +a
WORK=${WORK:-$PWD/work}
mkdir -p "$WORK"
cd "$WORK"
if [ ! -f system.zip ]; then
    curl -fsSL --retry 4 -o official.zip "https://github.com/termux/termux-packages/releases/download/bootstrap-2026.02.12-r1%2Bapt.android-7/bootstrap-x86_64.zip"
    echo "b7fd0f2e3a4de534be3144f9f91acc768630fc463eaf134ab2e64c545e834f7a  official.zip" | sha256sum -c
    python3 "$here/../apk/rename-bootstrap.py" official.zip system.zip com.termux "$PKG"
    bash "$here/fake-deb.sh" hermes-agent.deb "$PKG"
fi
cp system.zip bootstrap-x86_64.zip
python3 "$SRC/apk/add-prefix.py" bootstrap-x86_64.zip "$PKG" >/dev/null
rm -f prefix.zip
python3 "$here/../apk/add-prefix.py" prefix.zip "$PKG" >/dev/null
script=$SRC/apk/build-app.sh
if ! grep -q 'WORK=' "$script"; then
    # 0.5 and earlier only knew the build container's paths, and arm64.
    sed -E "s#^cd /home/builder\$#cd $WORK#; s#^export ANDROID_HOME=.*#true#; s#^ARCH=.*#ARCH=x86_64#; s#^ABI=.*#ABI=x86_64#; s#for other in arm i686 x86_64#for other in arm i686 aarch64#" "$script" > old-build-app.sh
    script=$PWD/old-build-app.sh
fi
ARCH=x86_64 ABI=x86_64 WORK=$WORK BOOTSTRAP=$PWD/bootstrap-x86_64.zip PREFIX_ZIP=$PWD/prefix.zip HERMES_DEB=$PWD/hermes-agent.deb \
    RES=$SRC/$RES_DIR FRONT=$SRC/$FRONT_DIR bash "$script"
cp termux-app/app/build/outputs/apk/debug/*x86_64.apk "$out"
ls -l "$out"
