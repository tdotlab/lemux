#!/bin/bash
# Builds a debug APK from termux-app, renamed to PKG/NAME, with BOOTSTRAP embedded and the launcher
# icon from RES. With FRONT set (Lemux) termux-app is stripped to its terminal and service, and
# everything a person sees comes from frontend/ (its apply.sh). Without it (Hermit) it stays Termux.
#
# Runs in ghcr.io/termux/package-builder as user "builder" (.github/workflows/apk.yml), or anywhere
# with an Android SDK and NDK: set WORK and ANDROID_HOME (.github/workflows/checks.yml does).
# Releases are arm64 only, since Nous publishes Hermes for aarch64 Termux alone; ARCH and ABI are
# there for the emulator check.
#
#   PKG=com.lmxlab NAME=Lemux LAB_VERSION=0.6.0 BOOTSTRAP=... RES=... FRONT=... [HERMES_DEB=...]
#   [PREFIX_ZIP=...] bash build-app.sh
set -euo pipefail

PKG=${PKG:-com.hermit}
NAME=${NAME:-Hermit}
LEAF=${PKG#com.}
ARCH=${ARCH:-aarch64}
ABI=${ABI:-arm64-v8a}
WORK=${WORK:-/home/builder}
BOOTSTRAP=${BOOTSTRAP:-$WORK/bootstrap-$ARCH.zip}
RES=${RES:-$WORK/lmx-res}
export ANDROID_HOME=${ANDROID_HOME:-$(echo /home/builder/lib/android-sdk-*)}
export ANDROID_SDK_ROOT=$ANDROID_HOME

# Same termux-app commit as Tenrex (codex-lab build-app.sh): upstream 0.118.0 plus fixes.
TERMUX_APP_REF=${TERMUX_APP_REF:-8629e632fcb95da272221be327db653fb24befe9}

cd "$WORK"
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

# versionCode always rises with LAB_VERSION. Lemux shows its own version; Hermit, which is still
# Termux, shows both.
LAB_VERSION=${LAB_VERSION:-0.1.0}
IFS=. read -r v_major v_minor v_patch <<< "$LAB_VERSION"
code=$((1180000 + v_major * 10000 + v_minor * 100 + ${v_patch:-0}))
version="0.118.0+$LEAF.$LAB_VERSION"
[ -n "${FRONT:-}" ] && version=$LAB_VERSION
sed -i -E "s/versionCode 118$/versionCode $code/; s/versionName \"0.118.0\"/versionName \"$version\"/" app/build.gradle
grep -q "versionCode $code" app/build.gradle
grep -q "versionName \"$version\"" app/build.gradle

if [ -n "${FRONT:-}" ]; then
    bash "$FRONT/apply.sh" "$FRONT" .
    sed -i 's/org.robolectric:robolectric:4.10"/org.robolectric:robolectric:4.14.1"/' app/build.gradle
    # Robolectric fetches its android-all jar from Maven Central at test time; behind a proxy, point
    # ROBOLECTRIC_DEPS at a folder holding it (see docs/TESTING.md).
    if [ -n "${ROBOLECTRIC_DEPS:-}" ]; then
        printf '\nandroid { testOptions { unitTests.all { systemProperty "robolectric.offline", "true"; systemProperty "robolectric.dependency.dir", "%s" } } }\n' "$ROBOLECTRIC_DEPS" >> app/build.gradle
    fi
fi
cp -r "$RES/." app/src/main/res/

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

if [ -n "${FRONT:-}" ]; then
    # The Linux side, our own files for it and Hermes are plain files in the APK, stored rather than
    # squeezed again (each is compressed inside). lemux/Setup and lemux/Prefix read them as streams.
    # Termux links the first into a native library instead, which Android then keeps a second copy of.
    assets=app/src/main/assets
    mkdir -p $assets
    cp "$BOOTSTRAP" $assets/bootstrap.zip
    [ -n "${PREFIX_ZIP:-}" ] && cp "$PREFIX_ZIP" $assets/prefix.zip
    [ -n "${HERMES_DEB:-}" ] && cp "$HERMES_DEB" $assets/hermes-agent.deb
    # What they take up unpacked, in 4 KB blocks, for the free space check.
    python3 - "$BOOTSTRAP" "${HERMES_DEB:-}" > $assets/sizes.properties <<'PY'
import subprocess, sys, tarfile, zipfile
def blocks(n): return (n + 4095) // 4096 * 4096
boot, deb = sys.argv[1:]
print("system=%d" % sum(blocks(i.file_size) or 4096 for i in zipfile.ZipFile(boot).infolist()))
if deb:
    import os
    p = subprocess.Popen(["dpkg-deb", "--fsys-tarfile", deb], stdout=subprocess.PIPE)
    print("hermes=%d" % sum(blocks(m.size) or 4096 for m in tarfile.open(fileobj=p.stdout, mode="r|")))
    if p.wait(): sys.exit("dpkg-deb failed")
    print("hermes_package=%d" % blocks(os.path.getsize(deb)))
PY
    cat $assets/sizes.properties
else
    # Hermit: linked into a library, as Termux does it.
    cp "$BOOTSTRAP" "app/src/main/cpp/bootstrap-$ARCH.zip"
    sum=$(sha256sum "$BOOTSTRAP" | cut -d' ' -f1)
    for other in arm i686 x86_64 aarch64; do
        [ $other = "$ARCH" ] || sed -i -E "/downloadBootstrap\(\"$other\"/d" app/build.gradle
    done
    sed -i -E "s/(downloadBootstrap\(\"$ARCH\", )\"[0-9a-f]+\"/\1\"$sum\"/" app/build.gradle
    grep -q "$sum" app/build.gradle
fi
sed -i "s/include 'x86', 'x86_64', 'armeabi-v7a', 'arm64-v8a'/include '$ABI'/; s/universalApk true/universalApk false/" app/build.gradle
sed -i "s/abiFilters 'x86', 'x86_64', 'armeabi-v7a', 'arm64-v8a'/abiFilters '$ABI'/" terminal-emulator/build.gradle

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
apk=$(echo app/build/outputs/apk/debug/*"$ABI".apk)
python3 - "$apk" "$ABI" "$BOOTSTRAP" "${FRONT:+lemux}" "${HERMES_DEB:-}" <<'PY'
import hashlib, sys, zipfile
apk, abi, bootstrap, lemux, deb = sys.argv[1:]
z = zipfile.ZipFile(apk)
def stored(name, path):
    info = z.getinfo(name)
    if info.compress_type != zipfile.ZIP_STORED:
        sys.exit(name + " is compressed")
    if hashlib.sha256(z.read(info)).digest() != hashlib.sha256(open(path, "rb").read()).digest():
        sys.exit(name + " differs from " + path)
    print("embedded:", name, info.file_size, "bytes")
if lemux:
    stored("assets/bootstrap.zip", bootstrap)
    if deb: stored("assets/hermes-agent.deb", deb)
elif open(bootstrap, "rb").read() not in z.read("lib/%s/libtermux-bootstrap.so" % abi):
    sys.exit("APK does not contain " + bootstrap)
PY
ls -l app/build/outputs/apk/debug/
