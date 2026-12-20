# Status

State as of 2026-12-20. Rewrite this file in place when it changes; Git keeps the history.

## What exists

| Thing | Version | State |
|---|---|---|
| **Lemux** (`com.lmxlab`), Hermes in the APK, native cohesive app | 0.4.0, tag `lemux-0.4.0` | Verified locally in Docker (`:app:assembleDebug`, `:app:lintDebug` 0 errors / 70 warnings, 10/10 `LemuxSmokeTest` Robolectric tests pass) and dispatched to CI. **Not yet run on a phone.** |
| Lemux 0.3.0 | tag `lemux-0.3.0` | Tested on a real arm64 phone (2026-12-20): offline bundled `.deb` install (~16 s), native ChatGPT device-code OAuth + live model picker via `hermes serve`, profile creation, and gateway all worked. Found a blank-chat `Composer` spacer height bug, a CLI telemetry prompt, cold-start waits, and terminal-fallback seams in `Files`/`Agent`/`Settings`. Superseded by 0.4.0 |
| Lemux 0.2.1 | tag `lemux-0.2.1` | Earlier launch-crash fix on the old download flow. Superseded |
| **Hermit** (`com.hermit`), spare terminal-only build | 0.1.1, tag `hermit-0.1.1` | 0.1.0 ran on a real arm64 phone 2026-12-20: Hermes 0.23.6 canary answered a chat turn (provider Nous, 5.5 s). 0.1.1 adds `hermes-extra` so Telegram installs without a compiler; verified in emulation only |
| Hermes retarget path | | Works under `com.lmxlab` and `com.hermit` in emulation: install, a real agent turn with a terminal tool call |

Where the work lives: `main` (now the GitHub default branch; the three older merged `claude/project-thread-*` branches were deleted). `main` also includes the GPLv3 `LICENSE`, `NOTICE`, and public-repo doc cleanup. A push to `main` that touches `apk/`, `prefix/`, `frontend/`, or the workflow starts an APK build, so put `[skip ci]` in docs-only commits (or when dispatching a release separately).

## What changed in 0.4.0

- **Fixed the blank-chat bug** (`Composer.java`): replaced the bare `new View(mActivity)` + `Ui.weight()` spacer (which expanded to full screen height under `AT_MOST` and crushed `ChatScreen`'s `RecyclerView` to 0 px) with `Ui.spacer(Context)` (`Space`, `0 x 1px`, weight `1`). Added a Robolectric layout regression test.
- **Cohesive chat UX** (`ChatDrawer`, `ChatScreen`, `HomeScreen`, `Composer`, `Runs`, `Hermes`): removed the horizontal pill-tab strip from `ChatScreen`, added a left slide-in `ChatDrawer` (agent switcher, primary `Chat with <Agent>`, 4 quick surfaces, searchable side chats), tappable centered agent header opening `AgentScreen`, `+` new side chat, branch (`POST /api/sessions/{id}/fork`), start-fresh primary rotation, mid-turn steering (`POST /v1/runs/{id}/steer`), `/` slash-command popup, expandable tool output (`tool_preview_chars=600`) and live thinking, and replaced `HomeScreen`'s ASCII pipe tree with cohesive Agent Cards.
- **Removed routine terminal seams**:
  - `FilesScreen`: added a native `Browse` tab (breadcrumbs, dotfiles toggle, `+` import/new file/new folder, `.env`/`.token` secret guard, long-press Send in chat / Share / Rename / Copy / Delete) and removed `"Folders open in the terminal"`. Added Share in `FileEditScreen`.
  - `ChannelsScreen`: native Telegram/Discord/Slack/etc. setup via `hermes serve` (`/api/messaging/platforms`, `PUT`, `/test`) with automatic `hermes-extra <platform>` install and gateway restart.
  - `SkillsScreen`: native `Installed` (enable/disable toggles via `PUT /api/skills/toggle`, edit `SKILL.md`, `+ New`, macOS/iOS skills collapsed at bottom on Android) and `Discover` (official catalog + hub search + preview + install/uninstall).
  - `RoutinesScreen`: native create/edit/pause/resume/run/delete via `/api/jobs`, schedule preset chips, delivery target toggle, and `RECENT RUNS` reading `cron/output/<jobId>/*.md`.
  - `SettingsScreen` + `patch-termux.py`: removed Termux's stock `SettingsActivity` seam (all triggers route to Lemux's `SettingsScreen`), added native terminal text size (`−`/`+`) and keep-screen-on controls, a clear `← Chat` pill on the terminal top bar, native `Check for updates` (apt upgrade via retarget hook), and a `Share anonymous usage stats` switch.
- **Cleaner startup & no surprise CLI prompts** (`Lemux.java`, `Gateway.java`, `WelcomeScreen.java`, `ModelSetup.java`, `Agents.java`): pre-settles Hermes's `telemetry.shared_metrics` (`offer_version: 2`) on install, startup heal, and profile creation; pre-warms `hermes serve` immediately after bundled install; starts `Gateway` early once OAuth or an API key succeeds; skips `gateway restart` when nothing is listening and polls every 350 ms.

## Known problems and traps

See [GOTCHAS.md](GOTCHAS.md). The ones that matter most right now:

1. Upstream's Termux lane is "currently broken"/frozen at the 2026-12-04 canary (`0.23.6~canary.20261204T064749Z`). If Nous stops publishing or changes the package name, the fallback is building Hermes from `scripts/termux/` ourselves (not started).
2. The bootstrap has two unfixed recipe faults, worked around in the APK build (`apk/fix-bootstrap.py`).
3. Actions artifact storage on the GitHub account has filled up before; `upload-artifact` is `continue-on-error` and the prerelease path does not use it.
4. Release APKs are published by dispatching `.github/workflows/apk.yml` on `main` (`inputs[env]=apk/lemux.env`).

## Next actions, in order

1. Put Lemux 0.4.0 on an arm64 phone (ask the maintainer first; never a 32-bit phone).
2. Verify chat rendering, drawer & side chats, mid-turn steering, slash commands, native `Browse`/`Skills`/`Routines`/`Channels`, and native `SettingsScreen`.
3. Triage whatever the phone surfaces; keep `LemuxSmokeTest` green before every APK.
