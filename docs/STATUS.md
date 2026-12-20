# Status

State as of 2026-12-20. Rewrite this file in place when it changes; Git keeps the history.
The brain note `projects/Lemux.md` (tdotlab/brain) carries the long-form log and the design
history.

## What exists

| Thing | Version | State |
|---|---|---|
| **Lemux** (`com.lmxlab`), Hermes in the APK, native setup and chat | 0.3.0, tag `lemux-0.3.0` | Compiles, lint clean, 7 Robolectric tests pass, embedded deb verified stored and byte-identical. **Never run on a phone.** APK ~350 MB |
| Lemux 0.2.1 | tag `lemux-0.2.1` | The 0.2.0 launch-crash fix alone, old flow (Hermes downloaded on first run, sign-in providers sent to the terminal). Superseded by 0.3.0. `lemux-0.2.0` crashed at launch |
| **Hermit** (`com.hermit`), spare terminal-only build | 0.1.1, tag `hermit-0.1.1` | 0.1.0 ran on a real arm64 phone 2026-12-20: Hermes 0.23.6 canary answered a chat turn (provider Nous, model solar-mini-4-5:free, 5.5 s). 0.1.1 adds `hermes-extra` so Telegram installs without a compiler; verified in emulation only |
| Hermes retarget path | | Works under `com.lmxlab` and `com.hermit` in emulation: install, a real agent turn with a terminal tool call |

Where the work lives: `main` (created 2026-12-20 from the Lemux 0.3.0 line; the GitHub default branch is still the old Hermit branch `claude/project-thread-33fb39` until the owner switches it to `main` in repo settings; an agent session cannot do that). The
older branches `claude/project-thread-p2fzgv` (the line `main` was cut from), `-87qits` (the docs) and
`-33fb39` (Hermit 0.1.1) are all contained in it. A push to `main` that touches `apk/`, `prefix/`,
`frontend/` or the workflow starts an APK build, so put `[skip ci]` in docs-only commits.

What 0.3.0 changed, in Taylor's words "no seams": Hermes comes inside the APK and installs itself on
first launch (no download, no terminal); picking a provider runs the whole setup natively through
`hermes serve` (ChatGPT/Codex, Nous, Copilot and other sign-ins as device-code or browser flows, API keys
validated and saved, model list with Hermes's recommended default, the full provider catalog under
"Every provider Hermes knows"). The terminal is now only a fallback after a failed install.

## What is verified, and how

- Compile, `:app:lintDebug`, `LemuxSmokeTest` (7 Robolectric tests, fake Hermes on 127.0.0.1:8652 and fake
  `hermes serve` on 8653; covers a ChatGPT device-code sign-in and an Anthropic API key end to end): yes.
- The `hermes serve` endpoints and bodies were read from Hermes 0.23.6's source (`hermes_cli/web_server.py`
  and friends), not exercised against a live backend. First thing to watch on a phone.
- Bundled deb: the same `retarget.py` that the emulated apt path proved; the xz repack is checked with
  `dpkg-deb -I` and a full file listing. The asset route itself (`dpkg -i` from the APK copy) has not run
  on Android yet.
- Hermes install and agent turn through the retarget hook, emulated arm64 (qemu): yes.
- Hermit 0.1.0 on a real phone: first chat turn only.
- On a real phone, **not** tested: Lemux itself (any version), the bundled install, `hermes serve` startup
  time and every sign-in flow; tool calls (terminal, Node, ffmpeg) inside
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

1. Put Lemux 0.3.0 on the S25 Ultra (main phone, arm64). Ask Taylor first; never the 32-bit A10e.
2. Walk the first run: Welcome (bundled install, should need no network), provider pick and its sign-in, Home,
   one chat turn, then a tool call. Time `hermes serve` startup; if it is slow, start it earlier.
3. Fix whatever the phone shows. Run `LemuxSmokeTest` before every APK.
4. Then the "no seams" work in [ROADMAP.md](ROADMAP.md).
