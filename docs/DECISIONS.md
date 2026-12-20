# Decisions

**Own repo, own package (2026-12-19, Taylor).** Lemux lives in `tdotlab/lemux` as Android
package `com.lmxlab`, so it installs beside Tenrex (`com.cdxlab`) and real Termux. The
Tenrex build machinery (Termux fork, CI bootstrap, APK assembly) is reused, not shared.

**Native Termux, not proot (2026-12-19, Taylor).** Hermes runs in the app's own prefix.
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

**Hermit first, a spare app (2026-12-19, Taylor).** Before Lemux has its own UI, CI builds
Hermit: terminal-only Termux with Hermes installable on first run. Taylor asked that it not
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

**Hermes's API server as the transport (2026-12-20, Taylor).** The app talks to Hermes over
its own HTTP API on 127.0.0.1 with a random key in `~/.hermes/.env`, not by driving the CLI.
Lemux uses port 8652 and Hermit 8642, each with its own prefix and `HERMES_HOME`, so they
never collide.

**One activity, terminal as a tab (2026-12-20).** The chat is patched into TermuxActivity
rather than added as a second activity, so there is one launcher entry, one task and one
bootstrap run, and the terminal is always a tap away.

**Only the default Hermes profile ships (2026-12-20, Taylor).** Other agents are created in
the app as Hermes profiles. The "make another agent" card on a one-agent home has an X.
