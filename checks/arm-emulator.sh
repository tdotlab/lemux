#!/bin/bash
# Lets an Android 11 emulator run our 32-bit ARM programs, and gives it a small phone's screen.
#
# Its image already translates ARM: apps, and programs through binfmt_misc. But the environment goes
# to the Intel translator first, whose linker refuses the ARM library our shells have in LD_PRELOAD
# (termux-exec). So a small Intel program in front of it takes LD_PRELOAD out. Here the packages do
# without termux-exec, which only matters to scripts that start with /usr/bin/env or /bin/sh.
set -euo pipefail
adb root; sleep 4; adb wait-for-device
adb shell getprop ro.product.cpu.abilist
tmp=$(mktemp -d)
cat > "$tmp/front.c" <<'C'
#include <stdlib.h>
#include <unistd.h>
int main(int argc, char **argv) {
    unsetenv("LD_PRELOAD");
    execv("/system/bin/ndk_translation_program_runner_binfmt_misc", argv);
    return 127;
}
C
"$ANDROID_HOME/ndk/29.0.14206865/toolchains/llvm/prebuilt/linux-x86_64/bin/x86_64-linux-android24-clang" -static -O2 -o "$tmp/arm-front" "$tmp/front.c"
adb push "$tmp/arm-front" /data/local/tmp/arm-front
cat > "$tmp/register.sh" <<'SH2'
setenforce 0
chmod 755 /data/local/tmp/arm-front
cd /proc/sys/fs/binfmt_misc
for t in exe:02 dyn:03; do
    echo -1 > arm_${t%:*}
    echo ":arm_${t%:*}:M::\\x7fELF\\x01\\x01\\x01\\x00\\x00\\x00\\x00\\x00\\x00\\x00\\x00\\x00\\x${t#*:}\\x00\\x28\\x00::/data/local/tmp/arm-front:P" > register
    cat arm_${t%:*}
done
wm size 720x1560
wm density 280
SH2
adb push "$tmp/register.sh" /data/local/tmp/register.sh
adb shell sh /data/local/tmp/register.sh
rm -rf "$tmp"
