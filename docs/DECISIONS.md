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
