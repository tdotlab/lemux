# Decisions

**Own repo, own package (2026-12-19).** Lemux lives in `tdotlab/lemux` as Android
package `com.lmxlab`, so it installs beside Tenrex (`com.cdxlab`) and real Termux. The
Tenrex build machinery (Termux fork, CI bootstrap, APK assembly) is reused, not shared.

**Native Termux, not proot (2026-12-19).** Hermes runs in the app's own prefix.
A proot Debian is the last resort for a single dependency that truly won't build.

**Consume Nous's arm64 deb, retargeted (2026-12-19).** Nous already builds a working
aarch64 Termux package with its own Python, Node and ffmpeg. Lemux installs it from the
official canary repo and rewrites `com.termux` to `com.lmxlab` in an apt hook, the same
trick Tenrex uses for every package. Building Hermes from `scripts/termux/` ourselves is the
fallback if Nous stops publishing or the retarget breaks something.

**Streaming retarget (2026-12-19).** Tenrex's in-memory retarget would need about 1.8 GB
for the Hermes deb. Lemux's `retarget.py` streams the archive instead (about 220 MB peak).

**Updates go through apt.** Hermes refuses to self-update on an apt install, so `pkg
upgrade hermes-agent` and the hook cover it. No patch to Hermes needed.

**Hermit first, a spare app (2026-12-19).** Before Lemux has its own UI, CI builds
Hermit: terminal-only Termux with Hermes installable on first run. The maintainer asked that it not
use the final app's package or name, so the real Lemux never replaces it and the phone keeps
a spare Termux. Package `com.hermit` (10 characters like `com.termux`, so the same-length
rename works, and it sorts between `com.android.shell` and `com.termux`, which keeps
termux-am's dex valid). The name: a hermit crab lives in a borrowed shell.

**Hermes installs on first run, not in the APK (2026-12-19).** TermuxInstaller reads the
whole bootstrap into memory; adding an 870 MB Hermes to it would not survive a phone.
`get-hermes` pulls it through apt and the retarget hook instead.

**Fix Tenrex's bootstrap in the APK build (2026-12-19).** The `ci-bootstrap-f1cec3c`
bootstrap has two faults that also affect Tenrex: `dpkg-perl` depends on `clang`, which
isn't in it, so apt refuses every install until it's fixed, and its second stage has an empty
package manager and arch, so no postinst runs on first launch. `apk/fix-bootstrap.py` drops
`dpkg-perl` and `dpkg-scanpackages` (nothing needs them) and fills both values in. The real
fix belongs in the bootstrap recipe in `codex-logged-in-armv7`.

**Hermes's API server as the transport (2026-12-20).** The app talks to Hermes over
its own HTTP API on 127.0.0.1 with a random key in `~/.hermes/.env`, not by driving the CLI.
Lemux uses port 8652 and Hermit 8642, each with its own prefix and `HERMES_HOME`, so they
never collide.

**One activity, terminal as a tab (2026-12-20).** The chat is patched into TermuxActivity
rather than added as a second activity, so there is one launcher entry, one task and one
bootstrap run, and the terminal is always a tap away.

**Only the default Hermes profile ships (2026-12-20).** Other agents are created in
the app as Hermes profiles. The "make another agent" card on a one-agent home has an X.

**The first-install Hermes is pinned; updates follow Nous's canary repo (2026-12-20).** The deb
bundled in the APK is pinned by URL and sha256 in `apk/lemux.env` (today
`0.23.6~canary.20261204T064749Z-1`), so a build is repeatable and first launch needs no network.
`get-hermes`/apt (fallback and updates) take whatever the canary repo serves. If Nous drops the
Termux lane, the fallback is building from Hermes's `scripts/termux/`.

**No Compose, no XML layouts (2026-12-20).** The native front end is views built in Java 8 code
so it compiles inside the termux-app Gradle project with only what Termux ships (AndroidX,
RecyclerView, Markwon), no new dependencies, and works at minSdk 21 (24 since 0.6).

**Design pass 3 is the foundation (2026-12-19).** Lean on the Hermes mobile app's layout but
cleaner: near-black monochrome, colour only from each agent. Pass 2 (moss palette, Figtree, tab bar,
agents rail) was rejected as "slop". Bots are slightly 3D (gloss, rim, contact shadow) and animate
(breathe, glance, blink, hop on tap) behind a Motion switch.

**Tests before APKs (2026-12-20).** Lemux 0.2.0 crashed at launch twice before anyone could run it.
`LemuxSmokeTest` drives each launch path against a fake Hermes and runs in the same container as the build.
It is the minimum gate; it does not replace a phone.

**Phone testing is the maintainer's call (standing).** Ask before installing anything on a phone. arm64 builds go
on a 64-bit phone; 32-bit phones are not a Lemux target.

**Docs live in the repo (2026-12-20).** Cloud sessions are throwaway and other agents (Gemini/Antigravity)
cannot read them, so the repo docs are the only memory. STATUS.md is rewritten in place;
history belongs to Git.

**Hermes ships inside the APK (2026-12-20: "It should already be installed").** As a stored
asset, not in the bootstrap (Termux reads the bootstrap zip into memory). First launch copies it out and
runs `dpkg -i`, so apt still owns the package and later upgrades work. Accepted cost: a ~350 MB APK, and the
asset copy stays on the phone. The CI recompresses the retargeted deb with xz, because `retarget.py` writes
gzip -1 (fast on a phone) and that would make it 335 MB instead of 197 MB.

**Setup drives Hermes's own backend, not a re-implementation (2026-12-20).** The maintainer allowed patching or
rewriting Hermes, but `hermes serve` (the headless server behind Hermes Desktop) already exposes provider
OAuth (device code and PKCE), key validation, `.env` writes, the model catalog with a recommended default,
and model selection with Hermes's own expensive-model guard. Lemux calls it on 127.0.0.1:8653 with its own
session token. Every Hermes provider works natively with no Lemux-side provider logic to keep in sync, and
no part of Hermes is stripped. The CLI paths stay as fallbacks if the backend does not come up.

**One app, not Termux with a chat on top (2026-12-21).** The maintainer: it "still really feels like
it's a Termex clone with Hermes pasted on top"; strip Termux down if needed; other things must still
run in the background, "a working computer", straight on Android's kernel. So Termux's activity,
installer, settings, help, plugin service and extra activities are deleted from the build, and Lemux
owns first launch, the notification, errors and updates. Kept: the emulator, the service, packages,
`sharedUserId` and the activity's class name. The `termux-*` commands stay because packages call
them; `lemux` is the name people see. Dropped with the plugin service: Termux:Tasker and other apps
running commands in Lemux.

**minSdk 24 (2026-12-21).** Android 5 and 6 can't run the current packages, so carrying their code
paths bought nothing.

**The Linux side is an asset, and smaller (2026-12-21).** As a native library Android kept a second,
unpacked copy of it (150 MB). As a stored asset it is read straight from the APK. 28 packages that
nothing uses are left out for another 268 MB.

**Thinking levels are per chat and travel with the message (2026-12-21).** Hermes takes
`model_options.reasoning` on each message, so the app keeps the choice and nothing in Hermes's
config changes. A chat with no choice sends nothing and follows `agent.reasoning_effort`.
