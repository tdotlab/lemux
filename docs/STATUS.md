# Status

State as of 2026-12-20. Rewrite this file in place when it changes; Git keeps the history.

## What exists

| Thing | Version | State |
|---|---|---|
| **Lemux** (`com.lmxlab`), Hermes in the APK, native cohesive app | 0.5.1, tag `lemux-0.5.1` | Hotfix for fresh-install `ENOENT` in `Lemux.run()` (missing `$HOME` before `Terminal 1` starts); verified in Docker (`16/16` `LemuxSmokeTest`, `:app:assembleDebug`, `:app:lintDebug` 0 errors). **Not yet run on a phone.** |
| Lemux 0.5.0 | tag `lemux-0.5.0` | Failed on fresh install (`error=2, No such file or directory` launching bash in missing `$HOME` because eager `Terminal 1` creation was removed). Fixed in 0.5.1 |
| Lemux 0.4.0 | tag `lemux-0.4.0` | Tested on a real arm64 phone (2026-12-20): chat rendering, drawer, dictation, voice turn, and look all improved markedly. Found secondary-profile `API_SERVER_KEY` 401 bug, terminal session multiplication, awkward provider-first model switching, camera `FileProvider` path error, duplicate model entries, and UX gap between main chat/side chats and cron/artifacts. Superseded by 0.5.0 |
| Lemux 0.3.0 | tag `lemux-0.3.0` | Tested on a real arm64 phone (2026-12-20): offline bundled `.deb` install (~16 s), native ChatGPT device-code OAuth + live model picker via `hermes serve`, profile creation, and gateway all worked. Found a blank-chat `Composer` spacer height bug, a CLI telemetry prompt, cold-start waits, and terminal-fallback seams in `Files`/`Agent`/`Settings`. Superseded by 0.4.0 |
| Lemux 0.2.1 | tag `lemux-0.2.1` | Earlier launch-crash fix on the old download flow. Superseded |
| **Hermit** (`com.hermit`), spare terminal-only build | 0.1.1, tag `hermit-0.1.1` | 0.1.0 ran on a real arm64 phone 2026-12-20: Hermes 0.23.6 canary answered a chat turn (provider Nous, 5.5 s). 0.1.1 adds `hermes-extra` so Telegram installs without a compiler; verified in emulation only |
| Hermes retarget path | | Works under `com.lmxlab` and `com.hermit` in emulation: install, a real agent turn with a terminal tool call |

Where the work lives: `main` (now the GitHub default branch; the three older merged `claude/project-thread-*` branches were deleted). `main` also includes the GPLv3 `LICENSE`, `NOTICE`, and public-repo doc cleanup. A push to `main` that touches `apk/`, `prefix/`, `frontend/`, or the workflow starts an APK build, so put `[skip ci]` in docs-only commits (or when dispatching a release separately).

## What changed in 0.5.0

- **Fixed secondary agent gateway key (401 bug)** (`Lemux`, `Hermes`, `Agents`, `Gateway`): `hermes profile create --clone` strips `API_SERVER_KEY` from the cloned profile's `.env`, causing `/p/<profile>/...` to reject requests with `Invalid gateway API key (API_SERVER_KEY)`. Lemux now provisions and sends a distinct per-profile `API_SERVER_KEY` (`ensureProfileApiKey`, `apiKey(profile)`), auto-heals existing profiles on startup (`ensureApiConfig()`), and queues pending gateway restarts in `Gateway.ensure()` so restarts triggered during boot are never dropped.
- **Main chat is Home; side chats live in the sidebar** (`LemuxActivity`, `ChatScreen`, `ChatDrawer`, `Agents`, `CreateScreen`, `SettingsScreen`): launches straight into the Home agent's main chat (default: Hermes) rather than an agents-and-chats list. Tapping the top agent header switches agents in place, opens the profile, or sets the Home agent (also configurable in Settings). Side chats stay cleanly isolated in `ChatDrawer` with search, pinning, branching, and a one-tap `Back to Home` pill when viewing another agent.
- **Grouped per-chat model picker & deduplication** (`ModelSetup`, `Composer`, `ChatScreen`, `AgentScreen`): added a compact tappable model pill at the bottom of the composer opening a grouped model picker sheet (configured providers, current model checked, live search filter, trimmed case-insensitive deduplication, fast gateway `/api/model/options?include_unconfigured=false` with `hermes serve` fallback). Per-chat selection locks onto the session via `POST /api/sessions/{id}/model`; provider auth stays in Settings / Profile.
- **Fixed terminal session multiplication & startup seams** (`patch-termux.py`, `AgentScreen`, `Lemux`): tapping Terminal always reattaches to the existing session instead of spawning duplicates; `onServiceConnected()` no longer eagerly spawns `Terminal 1` before bootstrap completes; `~/.hushlogin` suppresses the stock Termux MOTD.
- **Fixed camera attachment & dictation timer** (`Files`, `LemuxActivity`): `Files.uri()` normalizes `/data/data/<pkg>/files` to `ctx.getFilesDir()` so `FileProvider` canonical path matching works on Android 10+ (fixes camera capture, Share, and Open). Post-permission dictation grant now calls `Composer.startDictation()` so the timer ticks live.
- **System files dropdowns & `Artifacts` tab** (`FilesScreen`): `System` keeps Hermes's three identity files (`SOUL.md`, `MEMORY.md`, `USER.md`) and config intact and turns `FOLDERS` into an expandable click-through file tree with inline dropdowns, indent guides, and a `.*` toggle. Replaced `By month` with a dedicated `Artifacts` tab (`All`, `Docs`, `Media`, `Code`, `Cron`) aggregating workspace files, plans, chat attachments, and cron outputs.
- **Cron visible & manageable from the profile** (`AgentScreen`, `RoutinesScreen`): renamed UI copy to `Cron` and surfaced active/paused cron jobs inline in the agent profile with `+ New`, tap-to-run/edit/pause/delete sheets, and a link to full run history.
- **Seamlessness pass**: opaque slide transitions in `LemuxActivity.push()`, friendlier first-run/channel/chat copy, removed remaining CLI command subtitles and `"Power-user shell"` jargon, and fixed 2-agent hero duplicate bot in `AgentScreen`.

## Known problems and traps

See [GOTCHAS.md](GOTCHAS.md). The ones that matter most right now:

1. Upstream's Termux lane is "currently broken"/frozen at the 2026-12-04 canary (`0.23.6~canary.20261204T064749Z`). If Nous stops publishing or changes the package name, the fallback is building Hermes from `scripts/termux/` ourselves (not started).
2. The bootstrap has two unfixed recipe faults, worked around in the APK build (`apk/fix-bootstrap.py`).
3. Actions artifact storage on the GitHub account has filled up before; `upload-artifact` is `continue-on-error` and the prerelease path does not use it.
4. Release APKs are published by dispatching `.github/workflows/apk.yml` on `main` (`inputs[env]=apk/lemux.env`).

## Next actions, in order

1. Put Lemux 0.5.0 on an arm64 phone (ask the maintainer first; never a 32-bit phone).
2. Verify secondary agent creation/chat (no 401), terminal reattach, composer model picker (grouped & deduplicated), camera capture, Home main chat + sidebar navigation, System files dropdowns, `Artifacts` tab, and inline `Cron` in the profile.
3. Triage whatever the phone surfaces; keep `LemuxSmokeTest` green before every APK.
