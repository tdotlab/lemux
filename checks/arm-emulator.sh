#!/bin/bash
# Lets an Intel Android 11 emulator run our 32-bit ARM programs, and gives it a small phone's screen.
#
# The emulator's image translates ARM apps itself, and that is what runs Lemux's own native code. It
# also takes ARM programs, but in this image one of those can't start another (fork fails with "Bad
# address"), which rules out a shell. So programs go to QEMU instead, with Android's 32-bit system
# libraries out of Termux's Docker image, by way of binfmt_misc and a small front program.
set -euo pipefail
IMAGE=mirror.gcr.io/termux/termux-docker@sha256:6bfeab1b2220579050fcca7e5b0d16c94fb87e6648b91228d3938376eebe586f
sudo apt-get update -qq
sudo apt-get install -y -qq qemu-user-static >/dev/null
adb root; sleep 4; adb wait-for-device
adb shell getprop ro.product.cpu.abilist
tmp=$(mktemp -d)
cid=$(docker create --platform linux/arm/v7 "$IMAGE" 2>/dev/null)
mkdir "$tmp/arm"
docker cp -q "$cid:/data/data/com.termux/files/usr/opt/aosp" "$tmp/arm/system"
docker rm "$cid" >/dev/null
cat > "$tmp/front.c" <<'C'
#include <stdlib.h>
#include <unistd.h>
/* The kernel's order (flag P): ourselves, the program's path, its argv[0], the rest. */
int main(int argc, char **argv) {
    char **a = calloc(argc + 5, sizeof *a);
    int n = 0;
    if (argc < 3) return 127;
    a[n++] = "qemu-arm-static"; a[n++] = "-L"; a[n++] = "/data/local/tmp/arm";
    a[n++] = "-0"; a[n++] = argv[2]; a[n++] = argv[1];
    for (int i = 3; i < argc; i++) a[n++] = argv[i];
    execv("/data/local/tmp/qemu-arm-static", a);
    return 127;
}
C
"$ANDROID_HOME/ndk/29.0.14206865/toolchains/llvm/prebuilt/linux-x86_64/bin/x86_64-linux-android24-clang" -static -O2 -o "$tmp/arm-front" "$tmp/front.c"
adb push "$tmp/arm" "$tmp/arm-front" /usr/bin/qemu-arm-static /data/local/tmp/ | tail -1
cat > "$tmp/register.sh" <<'SH2'
setenforce 0
cd /data/local/tmp
chmod 755 arm-front qemu-arm-static
chmod -R a+rX arm
cd /proc/sys/fs/binfmt_misc
for t in exe:02 dyn:03; do
    echo -1 > arm_${t%:*}
    printf '%s' ':arm_'"${t%:*}"':M::\x7fELF\x01\x01\x01\x00\x00\x00\x00\x00\x00\x00\x00\x00\x'"${t#*:}"'\x00\x28\x00::/data/local/tmp/arm-front:P' > register
    head -2 arm_${t%:*}
done
wm size 720x1560
wm density 280
SH2
adb push "$tmp/register.sh" /data/local/tmp/register.sh >/dev/null
adb shell sh /data/local/tmp/register.sh
rm -rf "$tmp"
