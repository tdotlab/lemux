# Status

State as of 2026-12-21. Rewrite this file in place when it changes; Git keeps the history.

## What exists

| Thing | Version | State |
|---|---|---|
| **Lemux** 0.6.1 (`com.lmxlab`) | tag `lemux-0.6.1`, prerelease | The 0.6.0 app with a new number, released for a page people can install from. |
| **Lemux** 0.6.0 (`com.lmxlab`) | tag `lemux-0.6.0`, prerelease | One app instead of Termux with a chat on top. Lint, 22 JVM tests and the emulator walk ([TESTING.md](TESTING.md)). Runs on the maintainer's phone, signed in and chatting with the real Hermes (2026-12-21). |
| Lemux 0.5.1 | tag `lemux-0.5.1` | Runs on the maintainer's phone (2026-12-21). Fixed the fresh-install `ENOENT` of 0.5.0 |
| Lemux 0.5.0 | tag `lemux-0.5.0` | Failed on fresh install (`error=2, No such file or directory` launching bash in missing `$HOME` because eager `Terminal 1` creation was removed). Fixed in 0.5.1 |
| Lemux 0.4.0 | tag `lemux-0.4.0` | Tested on a real arm64 phone (2026-12-20): chat rendering, drawer, dictation, voice turn, and look all improved markedly. Found secondary-profile `API_SERVER_KEY` 401 bug, terminal session multiplication, awkward provider-first model switching, camera `FileProvider` path error, duplicate model entries, and UX gap between main chat/side chats and cron/artifacts. Superseded by 0.5.0 |
| Lemux 0.3.0 | tag `lemux-0.3.0` | Tested on a real arm64 phone (2026-12-20): offline bundled `.deb` install (~16 s), native ChatGPT device-code OAuth + live model picker via `hermes serve`, profile creation, and gateway all worked. Found a blank-chat `Composer` spacer height bug, a CLI telemetry prompt, cold-start waits, and terminal-fallback seams in `Files`/`Agent`/`Settings`. Superseded by 0.4.0 |
| Lemux 0.2.1 | tag `lemux-0.2.1` | Earlier launch-crash fix on the old download flow. Superseded |
| **Hermit** (`com.hermit`), spare terminal-only build | 0.1.1, tag `hermit-0.1.1` | 0.1.0 ran on a real arm64 phone 2026-12-20: Hermes 0.23.6 canary answered a chat turn (provider Nous, 5.5 s). 0.1.1 adds `hermes-extra` so Telegram installs without a compiler; verified in emulation only |
| Hermes retarget path | | Works under `com.lmxlab` and `com.hermit` in emulation: install, a real agent turn with a terminal tool call |

Where the work lives: `main` (now the GitHub default branch; the three older merged `claude/project-thread-*` branches were deleted). `main` also includes the GPLv3 `LICENSE`, `NOTICE`, and public-repo doc cleanup. A push to `main` that touches `apk/`, `prefix/`, `frontend/`, or the workflow starts an APK build, so put `[skip ci]` in docs-only commits (or when dispatching a release separately).

## What changed in 0.6.0

- **Termux's own screens are gone** (`patch-termux.py`, `patch-manifest.py`): its activity, installer, settings, help, styling, report and share pages, plugin service, TV launcher, notifications and login text. What stays underneath is in [ARCHITECTURE.md](ARCHITECTURE.md).
- **The terminal is a page of Lemux** (`TerminalScreen`, `Terminals`): same bar, fonts and colours as the rest, one switcher for the open terminals, `lemux storage|awake|open|share` in place of `termux-*`.
- **First launch is one run with a progress bar** (`Setup`), checks for free space first, says what went wrong in words, and carries on if the app is left.
- **One notification that says what is happening** (`Background`): who is working, open terminals, background programs. Quit also stops Hermes.
- **Updates reach the Linux side** (`Prefix`).
- **Drawer** (`ChatDrawer`): every agent with its chats nested, search, swipe.
- **Thinking**: a level beside the model name, per chat (`Reasoning`); what the model thought in each turn's work row, with an "Always show thinking" switch.
- **Smaller**, measured on the arm64 build: the app file is 282 MB instead of 352 MB, the Linux side unpacks to 214 MB instead of 478 MB, and Android no longer keeps a second 151 MB copy of it. A new install ends up about 0.5 GB smaller. An update saves about 0.2 GB: packages already installed stay.
- Share text, pictures and files into the main chat from other apps; a Terminal shortcut on the icon's long-press menu.

## Known problems and traps

See [GOTCHAS.md](GOTCHAS.md). The ones that matter most right now:

1. Upstream's Termux lane is "currently broken"/frozen at the 2026-12-04 canary (`0.23.6~canary.20261204T064749Z`). If Nous stops publishing or changes the package name, the fallback is building Hermes from `scripts/termux/` ourselves (not started).
2. The bootstrap has two unfixed recipe faults, worked around in the APK build (`apk/fix-bootstrap.py`).
3. Actions artifact storage on the GitHub account has filled up before; `upload-artifact` is `continue-on-error` and the prerelease path does not use it.
4. Release APKs are published by dispatching `.github/workflows/apk.yml` on `main` (`inputs[env]=apk/lemux.env`).

## Next actions, in order

1. On the phone, updating 0.6.0 over 0.5.1: agents, chats and keys still there; a real turn with thinking and a level; `pkg install`; a program left running with the app swiped away overnight; the terminal's keyboard and selection.
2. Then trim repeated menus, and move the gateway log, port and restart to an Advanced page.
