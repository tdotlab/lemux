#!/bin/bash
# Runs inside ghcr.io/termux/package-builder as user "builder" (see .github/workflows/apk.yml).
# Builds a debug APK of termux-app renamed to PKG/NAME, with BOOTSTRAP embedded and the
# launcher icon from RES. With FRONT set (Lemux) it also adds the native chat from frontend/.
# arm64 only: Nous publishes Hermes for aarch64 Termux alone.
#
#   PKG=com.lmxlab NAME=Lemux LAB_VERSION=0.3.0 BOOTSTRAP=... RES=... FRONT=... [HERMES_DEB=...] bash build-app.sh
set -euo pipefail

PKG=${PKG:-com.hermit}
NAME=${NAME:-Hermit}
LEAF=${PKG#com.}
ARCH=aarch64
ABI=arm64-v8a
BOOTSTRAP=${BOOTSTRAP:-/home/builder/bootstrap-$ARCH.zip}
RES=${RES:-/home/builder/lmx-res}
export ANDROID_HOME=$(echo /home/builder/lib/android-sdk-*)
export ANDROID_SDK_ROOT=$ANDROID_HOME

# Same termux-app commit as Tenrex (codex-lab build-app.sh): upstream 0.118.0 plus fixes.
TERMUX_APP_REF=${TERMUX_APP_REF:-8629e632fcb95da272221be327db653fb24befe9}

cd /home/builder
if [ ! -d termux-app/.git ]; then
    git init -q termux-app
    git -C termux-app remote add origin https://github.com/termux/termux-app
fi
cd termux-app
if [ "$(git rev-parse -q --verify HEAD 2>/dev/null)" != "$TERMUX_APP_REF" ]; then
    git fetch -q --depth 1 origin "$TERMUX_APP_REF"
    git checkout -q --force FETCH_HEAD
fi
git log -1 --format='termux-app %H %cs'
git reset -q --hard
git clean -qfd

mods="app terminal-emulator terminal-view termux-shared"

# Upstream 0.118.0 plus our version: 0.1.0 -> versionName 0.118.0+hermit.0.1.0, code 1180100.
LAB_VERSION=${LAB_VERSION:-0.1.0}
IFS=. read -r v_major v_minor v_patch <<< "$LAB_VERSION"
code=$((1180000 + v_major * 10000 + v_minor * 100 + ${v_patch:-0}))
sed -i -E "s/versionCode 118$/versionCode $code/; s/versionName \"0.118.0\"/versionName \"0.118.0+$LEAF.$LAB_VERSION\"/" app/build.gradle
grep -q "versionCode $code" app/build.gradle

cp -r "$RES/." app/src/main/res/

# Lemux: the native chat front end (frontend/), patched into TermuxActivity before the rename.
# Hermit builds leave FRONT unset and stay plain Termux.
if [ -n "${FRONT:-}" ]; then
    cp -r "$FRONT/java/." app/src/main/java/
    cp -r "$FRONT/res/." app/src/main/res/
    # JVM smoke tests (Robolectric); only run when GRADLE_TASKS asks for them.
    cp -r "$FRONT/test/java/." app/src/test/java/
    sed -i 's/org.robolectric:robolectric:4.10"/org.robolectric:robolectric:4.14.1"/' app/build.gradle
    # Robolectric fetches its android-all jar from Maven Central at test time; behind a proxy, point
    # ROBOLECTRIC_DEPS at a folder holding it (see docs/TESTING.md).
    if [ -n "${ROBOLECTRIC_DEPS:-}" ]; then
        printf '\nandroid { testOptions { unitTests.all { systemProperty "robolectric.offline", "true"; systemProperty "robolectric.dependency.dir", "%s" } } }\n' "$ROBOLECTRIC_DEPS" >> app/build.gradle
    fi
    mkdir -p app/src/main/assets
    cp -r "$FRONT/assets/." app/src/main/assets/
    python3 "$FRONT/patch-termux.py" .
    python3 "$FRONT/patch-manifest.py" app/src/main/AndroidManifest.xml
    grep -q 'android.permission.RECORD_AUDIO' app/src/main/AndroidManifest.xml
    grep -q fileprovider app/src/main/AndroidManifest.xml
fi

# com.termux:termux-am-library and its com.termux.am classes are a third-party dependency;
# renaming them would break the build.
grep -rIl -e 'com\.termux' -e 'com/termux' -e 'com_termux' $mods --exclude-dir=build |
    xargs perl -pi -e "
        s/com\\.termux(?!:termux-am-library|\\.am\\b|\\.termuxam)/$PKG/g;
        s/\"com\\/termux\\//\"com\\/$LEAF\\//g;
        s/Java_com_termux_/Java_com_${LEAF}_/g;"
find $mods -type d -path '*/com/termux' -not -path '*/build/*' | while read -r d; do
    mv "$d" "${d%/termux}/$LEAF"
done

sed -i "s/<!ENTITY TERMUX_APP_NAME \"Termux\">/<!ENTITY TERMUX_APP_NAME \"$NAME\">/" \
    app/src/main/res/values/strings.xml termux-shared/src/main/res/values/strings.xml
sed -i "s/manifestPlaceholders.TERMUX_APP_NAME = \"Termux\"/manifestPlaceholders.TERMUX_APP_NAME = \"$NAME\"/" app/build.gradle
sed -i "s/TERMUX_APP_NAME = \"Termux\";/TERMUX_APP_NAME = \"$NAME\";/" \
    termux-shared/src/main/java/com/$LEAF/shared/termux/TermuxConstants.java

# Lemux: Hermes itself, installed from the APK on first launch (Lemux.installBundled). Stored,
# not deflated: it's already xz inside, and stored assets stream without inflating.
if [ -n "${HERMES_DEB:-}" ]; then
    mkdir -p app/src/main/assets
    cp "$HERMES_DEB" app/src/main/assets/hermes-agent.deb
    printf '\nandroid { androidResources { noCompress "deb" } }\n' >> app/build.gradle
fi

# Embed our bootstrap instead of downloading upstream's com.termux ones.
cp "$BOOTSTRAP" "app/src/main/cpp/bootstrap-$ARCH.zip"
sum=$(sha256sum "$BOOTSTRAP" | cut -d' ' -f1)
for other in arm i686 x86_64; do
    sed -i -E "/downloadBootstrap\(\"$other\"/d" app/build.gradle
done
sed -i -E "s/(downloadBootstrap\(\"$ARCH\", )\"[0-9a-f]+\"/\1\"$sum\"/" app/build.gradle
sed -i "s/include 'x86', 'x86_64', 'armeabi-v7a', 'arm64-v8a'/include '$ABI'/; s/universalApk true/universalApk false/" app/build.gradle
sed -i "s/abiFilters 'x86', 'x86_64', 'armeabi-v7a', 'arm64-v8a'/abiFilters '$ABI'/" terminal-emulator/build.gradle

grep -q "$sum" app/build.gradle
grep -q "include '$ABI'$" app/build.gradle
grep -q "TERMUX_APP_NAME \"$NAME\"" app/src/main/res/values/strings.xml
grep -q "ic_${LEAF}_foreground" app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml
if grep -rInP 'com\.termux(?!:termux-am-library|\.am\b|\.termuxam)|"com/termux/|Java_com_termux_' $mods --exclude-dir=build; then
    echo "old package name left behind" >&2
    exit 1
fi

# The native build does not notice a changed .incbin file and would keep an old bootstrap.
rm -rf app/build app/.cxx
GRADLE_TASKS=${GRADLE_TASKS:-:app:assembleDebug}
eval ./gradlew --no-daemon --console=plain "$GRADLE_TASKS"
[ "$GRADLE_TASKS" = ":app:assembleDebug" ] || exit 0
python3 - app/build/outputs/apk/debug/*"$ABI".apk "lib/$ABI/libtermux-bootstrap.so" "$BOOTSTRAP" <<'PY'
import sys, zipfile
apk, lib, bootstrap = sys.argv[1:]
if open(bootstrap, "rb").read() not in zipfile.ZipFile(apk).read(lib):
    sys.exit("APK does not contain " + bootstrap)
print("bootstrap embedded:", bootstrap)
PY
if [ -n "${HERMES_DEB:-}" ]; then
    python3 - app/build/outputs/apk/debug/*"$ABI".apk "$HERMES_DEB" <<'PY'
import hashlib, sys, zipfile
apk, deb = sys.argv[1:]
z = zipfile.ZipFile(apk)
info = z.getinfo("assets/hermes-agent.deb")
if info.compress_type != zipfile.ZIP_STORED:
    sys.exit("assets/hermes-agent.deb is compressed")
want = hashlib.sha256(open(deb, "rb").read()).hexdigest()
got = hashlib.sha256(z.read(info)).hexdigest()
if want != got:
    sys.exit("assets/hermes-agent.deb differs from " + deb)
print("hermes embedded:", info.file_size, "bytes, sha256", got)
PY
fi
ls -l app/build/outputs/apk/debug/
