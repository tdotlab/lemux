# Build and CI

Everything is built by GitHub Actions in `tdotlab/lemux`. There is no desktop build any more.
This page is the how-to; why the pieces exist is in [ARCHITECTURE.md](ARCHITECTURE.md).

## Publish an APK

1. Edit the code. Run the smoke test and lint if you can ([TESTING.md](TESTING.md)).
2. Bump `LAB_VERSION` in `apk/lemux.env` (Lemux) or `apk/apk.env` (Hermit). Published APKs are never replaced; the workflow refuses a tag that exists.
3. Push. On a branch, `checks.yml` lints, tests and walks through the app ([TESTING.md](TESTING.md)) and publishes nothing. On `main`, a push touching `apk/**`, `prefix/**`, `frontend/**` or the workflow builds Lemux and uploads the APK as workflow artifact `com.lmxlab-arm64` (`continue-on-error`, storage may be full).
4. To publish, dispatch the workflow with input `env` (`apk/lemux.env` or `apk/apk.env`). It builds that env's APK and creates prerelease `<name>-<LAB_VERSION>` (e.g. `lemux-0.2.1`, `hermit-0.1.1`) with the APK and `SHA256SUMS`. The page comes from `apk/notes/<name>-<LAB_VERSION>.md` when that file exists (the workflow fills in its `@...@` blanks: size, checksum, build link); without one it lists the build inputs and says "(untested)".

Dispatch from a cloud session (the `gh release` and GraphQL paths are blocked there; REST works):

```sh
gh api -X POST repos/tdotlab/lemux/actions/workflows/apk.yml/dispatches \
  -f ref=main -f 'inputs[env]=apk/lemux.env'
gh api repos/tdotlab/lemux/actions/runs --jq '.workflow_runs[0] | [.id,.status,.conclusion]'
```

Logs are only readable after a job ends. Creating a release directly from a cloud session is refused
(403), so always go through the workflow.

## What the workflow does (`.github/workflows/apk.yml`, ~25-35 min)

1. **Inputs**: source the chosen env file; `RES_DIR`, `FRONT_DIR` default to Hermit's values.
2. **Bootstrap**: download `bootstrap-aarch64.zip` from the prerelease `BOOTSTRAP_TAG` in the public repo
   `tdotlab/codex-logged-in-armv7`, check `BOOTSTRAP_SHA256`, then
   `apk/rename-bootstrap.py` (`com.cdxlab` -> `PKG`; handles gzip man pages, dpkg md5sums, the `am.apk`
   dex checksum + SHA-1), `apk/fix-bootstrap.py` (drop `DROP_PACKAGES`, fill empty `TERMUX_PACKAGE_MANAGER`/`ARCH`),
   `apk/add-prefix.py` (merge `prefix/`, swapping `com.lmxlab` for `PKG` inside the files).
3. **Hermes** (when `HERMES_DEB_URL` is set, i.e. Lemux): download the deb, check `HERMES_DEB_SHA256`,
   retarget it with `prefix/libexec/lmxlab/retarget.py --deb` (package swapped to `PKG`), fail if any
   `com.termux/` path is left, re-xz the data member (335 MB -> 197 MB).
4. **Builder**: `ghcr.io/termux/package-builder` container, files copied in with `docker cp`.
5. **APK**: `apk/build-app.sh` checks out termux-app at the pinned commit, applies
   `frontend/` when `FRONT` is set (`apply.sh`), stores the bootstrap, `prefix.zip`, the Hermes deb and
   `sizes.properties` as assets, renames the package, builds `:app:assembleDebug` arm64,
   then checks the bootstrap and the Hermes asset (stored, same sha256) are in the APK.
6. Upload artifact (optional), prerelease (dispatch only). Lemux APKs are ~350 MB with Hermes inside.

The inputs: `PKG`, `NAME`, `LAB_VERSION`, `RES_DIR` (launcher icon), `FRONT_DIR` (empty for Hermit),
`BOOTSTRAP_TAG`, `BOOTSTRAP_SHA256`, `BOOTSTRAP_PKG`, `DROP_PACKAGES`, and for Lemux `HERMES_DEB_URL` +
`HERMES_DEB_SHA256` (empty URL = no bundled Hermes; the app falls back to `get-hermes`). To move to a
newer Hermes, change both and bump `LAB_VERSION`. The package must be 10 characters,
start with `com.`, and sort between `com.android.shell` and `com.termux` (termux-am's dex string table must
stay ordered; `com.tnxlab` fails, `com.lmxlab`, `com.hermit`, `com.tenrex` pass).

## Where the bootstrap comes from

`tdotlab/codex-logged-in-armv7` (public) builds it: workflows `termux-bootstrap.yml` plus
`bootstrap-stage.yml`, three chained 290-minute stages (a full Termux bootstrap compile is hours), state
passed between stages as artifacts, result published as prerelease `ci-bootstrap-<sha>` with
`bootstrap-aarch64.zip`. Pinned termux-packages commit `b86aa10b`. The current good one is
`ci-bootstrap-f1cec3c`, built for package `com.cdxlab`, which is why the renamer exists: renaming takes
about 15 s per architecture, a rebuild takes hours. Do not rebuild casually.

## Local checks without CI

Compile or run the smoke test in the same container the workflow uses (unprivileged; no `--privileged`):

```sh
dockerd >/tmp/dockerd.log 2>&1 &            # cloud boxes ship Docker with the daemon off
docker pull mirror.gcr.io/library/<image>    # Docker Hub returns 429 from these boxes
docker pull ghcr.io/termux/package-builder:latest
```

`GRADLE_TASKS=":app:assembleDebug :app:lintDebug"` with `build-app.sh`'s environment compiles and lints;
`:app:testDebugUnitTest --tests '*LemuxSmokeTest*'` runs the smoke test. Behind the cloud proxy, Gradle needs the
proxy CA in a Java truststore, and Maven Central may return 429: use an init script that points Gradle at
`https://maven-central.storage-download.googleapis.com/maven2`. Recipes and the Robolectric jar workaround are
in [TESTING.md](TESTING.md) and [FRONTEND.md](FRONTEND.md).

## Emulating the phone

`test/emu/emu.sh` builds an emulated arm64 `com.lmxlab` prefix in Docker (termux-docker aarch64 under
qemu-user-static, binfmt flags `F`/`POF`, no `--privileged`), installs Hermes through the real hook, and runs
a smoke test against `test/mockllm.py`. Use `hermes-agent --query`, not `hermes -z` (a 10 s websocket timeout
trips under emulation), and expect the gateway watchdog to trip too. Details: [HERMES-ON-TERMUX.md](HERMES-ON-TERMUX.md).

## Housekeeping

- Actions artifact storage on the account is small. Every APK run adds ~150-570 MB. Delete stale artifacts before relying on `upload-artifact`; the prerelease does not need it.
- Releases and tags are the durable record of what was built. Do not delete them.
- Keep personal details out of this repo; it is public.
