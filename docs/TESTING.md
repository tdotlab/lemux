# Testing

Three layers, all in `.github/workflows/checks.yml` on every branch push: lint, the JVM smoke tests,
and a walk through the app on an emulator. None of them runs the real Hermes or our arm64 packages;
that takes a phone (or `test/emu`, for the packages alone).

## The walk (`checks/`)

`checks/walk.py` installs Lemux on an x86_64 Android 15 emulator and uses it the way someone new to it
would: too little storage, first launch, sign-in, a chat with thinking and a tool, the drawer, the
terminal, a background program with the app swiped away, the notification, sharing into it, a crash,
Quit. `walk.py update` does the same to 0.5.1 and then updates it in place. It fails on anything
missing from the screen, on a crash, and on the word Termux anywhere a person can read.

What stands in: Termux's own x86_64 bootstrap for ours (arm64 only), a small `hermes-agent` package
whose `hermes` only logs (`fake-deb.sh`), and `fake_hermes.py` answering Hermes's two APIs. Pictures
come out of the job log: `gh api repos/tdotlab/lemux/actions/jobs/ID/logs > log; checks/shots.py unpack log shots`.

## The 32-bit screen test (`checks-32bit.yml`)

There is no 32-bit Hermes, so no 32-bit release. `checks/build-32bit.sh` builds one to try the screens on
such a phone: our own 32-bit packages, trimmed like the arm64 ones (83 MB app, 190 MB unpacked), and a
stand-in Hermes that answers on the phone itself (`hermes-on-phone.sh` in front of `fake_hermes.py --phone`).
The same walk runs on an Android 11 emulator with a 720x1560 screen. `arm-emulator.sh` has what it took to
run ARM programs there: QEMU instead of the image's own translator, whose programs can't fork, and SELinux
permissive before Android starts, so apps get no system call filter. ARM native code still can't open a
terminal there, so a second build with only that library in Intel walks the terminal.

## JVM smoke tests (Robolectric)

`frontend/test/java/com/termux/app/lemux/LemuxSmokeTest.java` drives `LemuxActivity` through
its launch paths on the JVM: Hermes not installed, installed but not signed in, signed in
(home screen + gateway against a fake Hermes on 127.0.0.1:8652), the crash report shown
on the next launch, and two full native setups against a fake `hermes serve` on 8653:
`chatGptSignInIsNative` (device-code start, poll, recommended model, exact `/api/model/set` body,
lands on Home and never touches the terminal) and `apiKeyIsCheckedAndSaved` (validate, `PUT /api/env`,
model set). It caught both 0.2.0 launch crashes (a `ClassCastException` in
a list row and a null session title), so run it before every APK.

The fake server is a raw `ServerSocket` (`serve(port)`; `com.sun.net.httpserver` was not
usable from the test). It records every request as
`"METHOD /path?query body"` in `mCalls`, and `backend(method, path)` holds the canned
`hermes serve` answers. Add a case there when the app calls a new endpoint, and assert the exact
body with `called(...)`.

It runs inside the same build container as the APK (`ghcr.io/termux/package-builder`), through
`apk/build-app.sh`, which copies `frontend/test/` into termux-app and bumps Robolectric to
4.14.1 (termux-app pins 4.10, which can't run on the container's JDK 21):

```sh
# as root in the container: the test writes the real app prefix
mkdir -p /data/data/com.lmxlab/files && chown -R builder /data/data/com.lmxlab
# as builder
PKG=com.lmxlab NAME=Lemux LAB_VERSION=0.4.0 \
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

`GRADLE_TASKS=":app:assembleDebug :app:lintDebug"` with the same environment. Add
`HERMES_DEB=<a retargeted deb>` to build with Hermes inside; with `GRADLE_TASKS` exactly
`:app:assembleDebug`, `build-app.sh` then checks the asset is stored and byte-identical.

A cloud session that already has the container set up (`lmx-build`, a `runtest.sh` wrapper holding the
environment above) runs: copy `frontend/` to `/home/builder/lmx-front` with `docker cp`, `chown -R builder`
as root, then `docker exec lmx-build bash /home/builder/runtest.sh` (override with `-e GRADLE_TASKS=...`).
Containers do not survive the session; rebuild from this page.

## Hermes in emulation

`test/emu/emu.sh` runs the Hermes deb under termux-docker:aarch64 with qemu; see
[HERMES-ON-TERMUX.md](HERMES-ON-TERMUX.md).

## On a phone

Ask the maintainer before installing anything. arm64 builds go on a 64-bit phone. If Lemux crashes, the
next launch shows the report (`files/lemux-crash.txt`) with Copy and Share buttons.
