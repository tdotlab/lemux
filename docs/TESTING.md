# Testing

## JVM smoke tests (Robolectric)

`frontend/test/java/com/termux/app/lemux/LemuxSmokeTest.java` drives `LemuxActivity` through
its launch paths on the JVM: Hermes not installed, installed but not signed in, signed in
(home screen + gateway against a fake Hermes on 127.0.0.1:8652), and the crash report shown
on the next launch. It caught both 0.2.0 launch crashes (a `ClassCastException` in
`HomeScreen.chatRow` and a null session title), so run it before every APK.

It runs inside the same build container as the APK (`ghcr.io/termux/package-builder`), through
`apk/build-app.sh`, which copies `frontend/test/` into termux-app and bumps Robolectric to
4.14.1 (termux-app pins 4.10, which can't run on the container's JDK 21):

```sh
# as root in the container: the test writes the real app prefix
mkdir -p /data/data/com.lmxlab/files && chown -R builder /data/data/com.lmxlab
# as builder
PKG=com.lmxlab NAME=Lemux LAB_VERSION=0.3.0 \
FRONT=/home/builder/lmx-front RES=/home/builder/lmx-res BOOTSTRAP=/home/builder/bootstrap-aarch64.zip \
ROBOLECTRIC_DEPS=/home/builder/robo \
GRADLE_TASKS=":app:testDebugUnitTest --tests '*LemuxSmokeTest*'" bash build-app.sh
```

Results land in `termux-app/app/build/test-results/testDebugUnitTest/*.xml`.

Robolectric downloads its Android jars from Maven Central at test time, which ignores Gradle's
repositories. Behind a proxy that blocks that, put these two jars in `ROBOLECTRIC_DEPS` (any
Maven Central mirror works, e.g. `maven-central.storage-download.googleapis.com/maven2`):

- `org/robolectric/android-all-instrumented/9-robolectric-4913185-2-i7/android-all-instrumented-9-robolectric-4913185-2-i7.jar` (the test's `sdk=28`)
- `org/robolectric/android-all-instrumented/15-robolectric-12650502-i7/android-all-instrumented-15-robolectric-12650502-i7.jar` (Robolectric loads resources with the newest SDK)

Without `ROBOLECTRIC_DEPS` it fetches them itself. Proxy and truststore setup for the
container is in [FRONTEND.md](FRONTEND.md).

## Lint and compile

`GRADLE_TASKS=":app:assembleDebug :app:lintDebug"` with the same environment.

## Hermes in emulation

`test/emu/emu.sh` runs the Hermes deb under termux-docker:aarch64 with qemu; see
[HERMES-ON-TERMUX.md](HERMES-ON-TERMUX.md).

## On a phone

Ask Taylor before installing anything. arm64 builds go on the S25 Ultra. If Lemux crashes, the
next launch shows the report (`files/lemux-crash.txt`) with Copy and Share buttons.
