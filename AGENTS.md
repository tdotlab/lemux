# Lemux

Hermes Agent's sister app to Tenrex: a Termux-based Android app (`com.lmxlab`) with Hermes
running natively in its prefix and native chat screens in front of the terminal. Read README.md
first, then docs/STATUS.md. Assume you have no access to earlier sessions: the docs are the memory.

## Map

- Where things stand and what is next: [docs/STATUS.md](docs/STATUS.md), [docs/ROADMAP.md](docs/ROADMAP.md)
- How it fits together: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md); native side detail [docs/FRONTEND.md](docs/FRONTEND.md)
- Why: [docs/DECISIONS.md](docs/DECISIONS.md). Traps: [docs/GOTCHAS.md](docs/GOTCHAS.md)
- Building, publishing, CI, the bootstrap: [docs/BUILD-AND-CI.md](docs/BUILD-AND-CI.md). Tests: [docs/TESTING.md](docs/TESTING.md)
- How Hermes gets in, upstream state, emulation: [docs/HERMES-ON-TERMUX.md](docs/HERMES-ON-TERMUX.md)

## Rules

- Native code is in `frontend/` (Java 8, views in code, minSdk 21; run `:app:lintDebug` and `LemuxSmokeTest` before every APK).
- Setup screens talk to `hermes serve` on 127.0.0.1:8653 (`Backend`, `ModelSetup`); chat talks to the gateway API on 8652. Don't send users to the terminal for anything routine; that is the product goal.
- APKs: `apk/` and `.github/workflows/apk.yml`. Lemux bundles the Hermes deb pinned in `apk/lemux.env` (`HERMES_DEB_URL`/`SHA256`). Lemux inputs in `apk/lemux.env`, Hermit (the spare terminal build, `com.hermit`) in `apk/apk.env`. Bump `LAB_VERSION` for every published APK; published APKs are never replaced.
- Files under `prefix/` install into `$PREFIX`; `apk/add-prefix.py` swaps `com.lmxlab` for the APK's package.
- Emulated test in `test/emu/emu.sh` (Docker + qemu, no `--privileged`). Ask before adding capabilities or `--privileged`, and before installing anything on a phone (arm64 builds go on the S25 Ultra, not the 32-bit A10e).
- Threads run in throwaway cloud containers: commit and push as you go. Update the docs (STATUS first) when something material changes; fix the existing doc, do not add a duplicate.
- Keep personal details out; this repo may go public.
- Long-form status and design history: the brain note `projects/Lemux.md` (tdotlab/brain).
