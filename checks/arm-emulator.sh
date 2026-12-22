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
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/personality.h>
#include <sys/prctl.h>
#include <sys/resource.h>
#include <sys/wait.h>
#include <unistd.h>
#define RUN "/system/bin/ndk_translation_program_runner_binfmt_misc"
#define BASH "/data/data/com.lmxlab/files/usr/bin/bash"
extern char **environ;
static void cat(FILE *o, const char *p) { char b[4096]; int n, f = open(p, O_RDONLY); fprintf(o, "--- %s\n", p); fflush(o); while (f >= 0 && (n = read(f, b, sizeof b)) > 0) write(fileno(o), b, n); close(f); }
int main(int argc, char **argv) {
    unsetenv("LD_PRELOAD");
    int fd = open(getenv("ARM_PROBE") ? getenv("ARM_PROBE") : "/data/data/com.lmxlab/files/probe.txt", O_CREAT | O_EXCL | O_WRONLY, 0644);
    if (fd >= 0) {
        FILE *o = fdopen(fd, "w");
        fprintf(o, "personality %x\n", personality(0xffffffff));
        cat(o, "/proc/self/status"); cat(o, "/proc/self/limits"); cat(o, "/proc/self/attr/current");
        for (char **e = environ; *e; e++) fprintf(o, "env %.200s\n", *e);
        for (int i = 0; i < argc; i++) fprintf(o, "arg %.200s\n", argv[i]);
        fflush(o);
        for (int v = 0; v < 16; v++) {
            pid_t p = fork();
            if (!p) {
                char *a[] = {RUN, BASH, "bash", "--version", 0};
                char *none[] = {"PATH=/system/bin", 0}, *few[] = {"PATH=/system/bin", "ANDROID_ROOT=/system", "ANDROID_DATA=/data", "ANDROID_ART_ROOT=/apex/com.android.art", "ANDROID_I18N_ROOT=/apex/com.android.i18n", "ANDROID_TZDATA_ROOT=/apex/com.android.tzdata", 0};
                struct rlimit r = {8 << 20, 8 << 20};
                if (v == 1) personality(0);
                if (v == 2) personality(ADDR_NO_RANDOMIZE);
                if (v == 3) personality(ADDR_COMPAT_LAYOUT);
                if (v == 4) setrlimit(RLIMIT_STACK, &r);
                if (v == 7) for (int i = 3; i < 1024; i++) if (i != fd) close(i);
                if (v == 7) prctl(PR_SET_DUMPABLE, 1);
                char *full[] = {RUN, BASH, BASH, "--version", 0}, *c[] = {RUN, BASH, BASH, "-c", "echo hi", 0}, *c2[] = {RUN, BASH, "bash", "-c", "echo hi", 0};
                if (v == 14) { execv(RUN, argv); _exit(126); }
                if (v != 13) { dup2(fd, 1); dup2(fd, 2); }
                if (v == 8) execv(RUN, argv);
                if (v == 9) execv(RUN, full);
                if (v == 10) execv(RUN, c);
                if (v == 11) execv(RUN, c2);
                if (v == 12) { setsid(); execv(RUN, argv); }
                if (v == 15) { close(0); open("/dev/null", O_RDONLY); execv(RUN, argv); }
                execve(RUN, a, v == 5 ? none : v == 6 ? few : environ);
                _exit(126);
            }
            int st = 0; waitpid(p, &st, 0);
            fprintf(o, "variant %d: exit %d signal %d\n", v, WIFEXITED(st) ? WEXITSTATUS(st) : -1, WIFSIGNALED(st) ? WTERMSIG(st) : 0);
            fflush(o);
        }
        fclose(o);
    }
    execv(RUN, argv);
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
    printf '%s' ':arm_'"${t%:*}"':M::\x7fELF\x01\x01\x01\x00\x00\x00\x00\x00\x00\x00\x00\x00\x'"${t#*:}"'\x00\x28\x00::/data/local/tmp/arm-front:P' > register
    cat arm_${t%:*}
done
wm size 720x1560
wm density 280
SH2
adb push "$tmp/register.sh" /data/local/tmp/register.sh
adb shell sh /data/local/tmp/register.sh
rm -rf "$tmp"
