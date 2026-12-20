# Gotchas

Things that cost time once. Check here before debugging build or Hermes trouble.

## Package rename

- The new package must be exactly 10 characters and must sort between `com.android.shell` and `com.termux` as a string, because ART rejects a dex whose string table is out of order and `termux-am`'s `am.apk` embeds the package name. `com.tnxlab` fails. `com.lmxlab`, `com.hermit`, `com.tenrex` work.
- A same-length rename lets prebuilt binaries and `.deb`s be rewritten byte-for-byte. A different length breaks offsets; never do it.
- If you ever rewrite a `termux-am` deb, the dex checksum and SHA-1 must be recomputed (`apk/rename-bootstrap.py` does it for the bootstrap; the apt hook's `retarget.py` does not).
- In-place APK updates keep the old bootstrap prefix; the bootstrap zip is only extracted on first install. A fix that lives in the bootstrap (like `fix-bootstrap.py`) does nothing for existing installs. Tenrex hit this and added `libexec/cdxlab/fix-prefix.sh`; Lemux has no such healer yet. Test with a fresh install.

## The shared bootstrap (`ci-bootstrap-f1cec3c`)

- `dpkg-perl` Depends on `clang`, which is not installed, so `apt` refuses every install ("Unmet dependencies"). Workaround: drop `dpkg-perl` and `dpkg-scanpackages` (`DROP_PACKAGES`, `apk/fix-bootstrap.py`).
- The second stage runs with `TERMUX_PACKAGE_MANAGER=""` and `TERMUX_PACKAGE_ARCH=""`, so no postinst runs on first launch (no editor/pager alternatives, no pyc). `fix-bootstrap.py` fills both. Root cause unfixed and unverified; the guess is termux-tools `configure.ac` testing `${VAR+set}` against exported-empty variables. Fixing it means a multi-hour rebuild in `codex-logged-in-armv7`.
- The bootstrap needs `python3` and `git` for Hermes.

## Hermes on Android

- Hermes's own lazy extra install (e.g. `hermes gateway restart` with Telegram configured) re-syncs everything and tries to compile every native dependency (pillow-heif first) with no compiler or Rust. Do not advise installing `libheif`, `clang`, `rust` or exporting `CC`; one user wasted 1 GB on that. Use `hermes-extra NAME`, which installs only the extra's pinned packages into the packaged venv with the bundled `uv`, `--constraints` from `pip freeze`, and the `*_NO_EXTENSIONS=1`/`TORNADO_EXTENSION=0` switches. Verified in emulation only; `hermes update` may undo it.
- Hermes refuses to self-update on an apt install; update with `pkg upgrade hermes-agent` (the retarget hook covers it).
- Hermes takes a dropped client connection as an interrupt. Never tie a chat stream's lifetime to a screen (`Runs` exists for this).
- Emulation trips the Hermes gateway watchdog and `hermes -z`'s 10 s websocket timeout. Use `hermes-agent --query`. Do not read an emulation timeout as a Hermes bug.
- Nous's Termux lane is a frozen canary ("currently broken" banner upstream, last build 2026-12-04, `0.23.6~canary.20261204T064749Z`). It requires a `com.termux` prefix, hence the retarget.
- Port: Lemux 8652, Hermit 8642. If a stock Hermes is on 8642 it is not Lemux's.

## Build and CI

- Termux's `TermuxInstaller` reads the whole bootstrap zip into memory. Do not embed Hermes (870 MB) in it; it rides as a stored APK asset instead.
- `retarget.py --deb` repacks data as gzip -1, which turns the 197 MB Hermes deb into 335 MB. The workflow re-xz's it before embedding. Keep the asset `noCompress` (`build-app.sh` appends it): aapt deflating 200 MB is slow and gains nothing on an xz payload.
- `build-app.sh` only runs its post-build checks (bootstrap and Hermes embedded) when `GRADLE_TASKS` is exactly `:app:assembleDebug`.
- `patch-termux.py` asserts every anchor. When upstream termux-app moves, the build fails by design; update the anchors rather than loosening the asserts. The termux-app commit is pinned.
- Robolectric 4.10 (termux-app's pin) cannot run on the container's JDK 21; `build-app.sh` bumps it to 4.14.1. Robolectric downloads its android-all jars from Maven Central at test time regardless of Gradle repos; see [TESTING.md](TESTING.md) for the proxy workaround.
- Actions artifact storage is full on the `tdotlab` account (2026-12-20); `upload-artifact` fails account-wide. The workflow marks it `continue-on-error`.
- `gh release download` uses GraphQL and fails in cloud sessions; fetch `releases/tags/<tag>` then `releases/assets/<id>` with `Accept: application/octet-stream` over REST. Creating releases from a cloud session is 403.
- Docker Hub returns 429; pull via `mirror.gcr.io/...`. Cloud boxes ship Docker but not a running daemon.
- Sandbox `tar` wrappers turn symlinks that point outside the tree into files; use `docker cp`, not `docker cp | tar`.
- proot + qemu 8.2 fails on `faccessat2`; use chroot under binfmt (`F` flag) with `--userspec=1000:1000`. Termux scripts refuse root and a root run leaves a second-stage `.lock`.

## App code

- 0.2.0 crashed on launch twice (a `ClassCastException` in `HomeScreen.chatRow` and a null session title). Both were invisible until a Robolectric launch test existed. Run it before every APK.
- Java 8 source level and minSdk 21: run `:app:lintDebug` to catch calls newer than API 21. Lambdas capture only effectively-final locals; reassigning an exit code before `a.ui(() -> ...)` fails the compile.
- `hermes serve` needs `HERMES_DASHBOARD_SESSION_TOKEN` (Lemux passes `file:~/.hermes/lemux-backend.token`) and the `X-Hermes-Session-Token` header on everything but `/api/status`. Calls for a non-default agent need `profile=<id>`, or they change the default agent.
- `POST /api/model/set` can answer `confirm_required` for expensive models; resend with `confirm_expensive_model: true` only after the user agrees (`ModelSetup.apply`).
- The terminal tab keeps Termux's own `terminal-view`; the chat never draws into it. The sessions drawer is disabled; the app's sessions sheet replaces it.
- Mockup gotcha: in the design canvas, CSS selectors do not reach SVG `<use>` clones; animate the bots' blink through a custom property (`var(--lx-blink)`), which does inherit. Only matters if the mockups are edited.

## People and process

- Ask before installing anything on a phone. arm64 builds go on the S25 Ultra (main phone), never the 32-bit A10e.
- No `--privileged` containers without asking.
- The mockup source (`kit.py`/`build.py`) was never kept; edit the boards in the design artifact directly.
