# Status

State as of 2026-12-20. Rewrite this file in place when it changes; Git keeps the history.
The brain note `projects/Lemux.md` (tdotlab/brain) carries the long-form log and the design
history.

## What exists

| Thing | Version | State |
|---|---|---|
| **Lemux** (`com.lmxlab`), native chat over Hermes | 0.2.1, tag `lemux-0.2.1` | Compiles, lint clean, Robolectric smoke test passes. **Never run on a phone.** Prerelease `lemux-0.2.0` exists but crashed at launch (two bugs, fixed in 0.2.1, found by the smoke test) |
| **Hermit** (`com.hermit`), spare terminal-only build | 0.1.1, tag `hermit-0.1.1` | 0.1.0 ran on a real arm64 phone 2026-12-20: Hermes 0.23.6 canary answered a chat turn (provider Nous, model solar-mini-4-5:free, 5.5 s). 0.1.1 adds `hermes-extra` so Telegram installs without a compiler; verified in emulation only |
| Hermes retarget path | | Works under `com.lmxlab` and `com.hermit` in emulation: install, a real agent turn with a terminal tool call |

Where the work lives: branch `claude/project-thread-p2fzgv` is the active line (tip when this was
written: `5db1a4e`, Lemux 0.2.1). The repo has no `main`; the remote HEAD is the older branch
`claude/project-thread-33fb39` (Hermit 0.1.1). A docs branch (`claude/project-thread-87qits`) carries
these docs on top of p2fzgv. Merging to a default branch is not done yet; ask Taylor first.

## What is verified, and how

- Compile, `:app:lintDebug`, `LemuxSmokeTest` (Robolectric, fake Hermes on 127.0.0.1:8652): yes.
- Hermes install and agent turn through the retarget hook, emulated arm64 (qemu): yes.
- Hermit 0.1.0 on a real phone: first chat turn only.
- On a real phone, **not** tested: Lemux itself (any version); tool calls (terminal, Node, ffmpeg) inside
  Hermes; gateway watchdog (emulation trips it, so it has never been seen healthy); Telegram/Slack gateway;
  `hermes update` behaviour after `hermes-extra`; voice to text; attachments and camera; bots' animation
  performance; the in-place update path.

## Known problems and traps

See [GOTCHAS.md](GOTCHAS.md). The ones that matter most right now:

1. Upstream's Termux lane is "currently broken"/frozen at the 2026-12-04 canary (`0.23.6~canary.20261204T064749Z`). If Nous stops publishing or changes the package name, the fallback is building Hermes from `scripts/termux/` ourselves (not started).
2. The bootstrap has two unfixed recipe faults, worked around in the APK build (`apk/fix-bootstrap.py`); the real fix needs a multi-hour bootstrap rebuild in the public recipe repo.
3. Actions artifact storage on the `tdotlab` account was full on 2026-12-20; `upload-artifact` is `continue-on-error` and the prerelease path does not use it.
4. Creating releases from a cloud session is refused (HTTP 403). Publish by dispatching the workflow (REST `actions/workflows/apk.yml/dispatches`), which creates the prerelease itself.

## Next actions, in order

1. Put Lemux 0.2.1 on the S25 Ultra (main phone, arm64). Ask Taylor first; never the 32-bit A10e.
2. Walk the first run: Welcome (install Hermes, ~200 MB), provider pick, Home, one chat turn, then a tool call.
3. Fix whatever the phone shows. Run `LemuxSmokeTest` before every APK.
4. Then the "no seams" work in [ROADMAP.md](ROADMAP.md).
