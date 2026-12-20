# Architecture

How Lemux fits together, from the outside in. Written so an agent that has never seen this
repo can find the right file. For why things are this way, see [DECISIONS.md](DECISIONS.md);
for what is done and what is not, [STATUS.md](STATUS.md).

## The one-paragraph version

Lemux is a fork of the Termux Android app, renamed to package `com.lmxlab`, with native
Java chat screens patched in front of Termux's terminal. A real Hermes Agent
(Nous Research) runs inside the app's own Termux prefix. The screens never run Hermes
in-process: they talk to Hermes's built-in HTTP API server on `127.0.0.1:8652`. Hermes comes from
Nous's official aarch64 Termux `.deb`, installed on first launch through `apt`, with every file
rewritten from `com.termux` to `com.lmxlab` on the way in. Everything is built in GitHub Actions;
no machine of Taylor's is involved.

```
 Android app  com.lmxlab  (termux-app 0.118.0 fork, same-length rename)
 +--------------------------------------------------------------------+
 | LemuxActivity (Java views)            TermuxActivity = terminal tab  |
 |   Screen stack: Welcome, Home, Chat,        (Termux's own terminal,   |
 |   Agent, Create, Files, FileEdit, Settings   patched colours/keys)    |
 |        |                                                              |
 |        | HTTP + SSE, Bearer API_SERVER_KEY                            |
 |        v                                                              |
 |  Hermes gateway (python, in $PREFIX)  127.0.0.1:8652                  |
 |    /p/<profile>/...  one Hermes profile = one "agent"                 |
 |    ~/.hermes/.env, config, sessions, SOUL.md MEMORY.md USER.md        |
 +--------------------------------------------------------------------+
   $PREFIX = /data/data/com.lmxlab/files/usr   (Termux bootstrap + hermes-agent deb)
```

## Repo map

| Path | Role |
|---|---|
| `frontend/java/com/termux/app/lemux/` | The native app: ~7,400 lines of plain Java views. Sources keep `com.termux` names; the rename happens at build time |
| `frontend/patch-termux.py` | Makes `TermuxActivity` extend `LemuxActivity`, moves the terminal into a tab, restyles it. Every anchor is asserted so an upstream change fails the build instead of half-patching |
| `frontend/patch-manifest.py` | Adds `RECORD_AUDIO` and a FileProvider (`<pkg>.fileprovider`) |
| `frontend/assets/fonts/` | Geist, Geist Mono |
| `frontend/test/` | Robolectric smoke test ([TESTING.md](TESTING.md)) |
| `prefix/` | Files that land inside `$PREFIX`: retarget hook, `get-hermes`, `hermes-extra`, Hermes apt source and key, login prompt |
| `apk/` | APK assembly scripts and the two inputs files (`lemux.env`, `apk.env`) ([BUILD-AND-CI.md](BUILD-AND-CI.md)) |
| `test/emu/emu.sh`, `test/mockllm.py` | Emulated arm64 prefix in Docker and a stub LLM server |
| `.github/workflows/apk.yml` | The only CI |

## Three layers

### 1. The Termux fork

`apk/build-app.sh` checks out `termux/termux-app` at a pinned commit (`8629e632...`, upstream
0.118.0 plus fixes, same as Tenrex), copies `frontend/` in, runs the two patchers, then renames
every `com.termux` to the target package (`com.lmxlab` or `com.hermit`) and builds a debug APK
with the bootstrap zip embedded. Package names are all exactly 10 characters on purpose:
`com.termux` -> `com.lmxlab` is a byte-for-byte rewrite, so the prebuilt bootstrap and Nous's
`.deb` can be rewritten without recompiling or shifting offsets. ARM64 only, because Nous
publishes Hermes for aarch64 Termux only.

Version scheme: `versionName = 0.118.0+<name>.<LAB_VERSION>`, `versionCode = 1180000 + major*10000 +
minor*100 + patch`. Debug-signed.

### 2. The prefix (bootstrap + Hermes)

The bootstrap zip is Tenrex's `ci-bootstrap-f1cec3c` (built in the public repo
`tdotlab/codex-logged-in-armv7`, for `com.cdxlab`). `apk/rename-bootstrap.py` renames it to the
target package, `apk/fix-bootstrap.py` drops the two broken packages and fills two empty
variables (see [GOTCHAS.md](GOTCHAS.md)), and `apk/add-prefix.py` merges `prefix/` into it.

Hermes is **not** in the APK (870 MB installed; Termux reads the whole bootstrap into memory).
On first run the Welcome screen runs `get-hermes`, which does `apt-get install hermes-agent`
from Nous's canary repo. An apt `Pre-Install-Pkgs` hook (`prefix/etc/apt/apt.conf.d/99lmxlab-retarget`)
passes each downloaded deb through `prefix/libexec/lmxlab/retarget.py`, which streams the archive and
rewrites `com.termux` to the app's package (about 220 MB peak instead of 1.8 GB in memory). Then
`hermes-extra telegram` adds the gateway extra without compiling (Hermes's own lazy install
rebuilds every native dependency and fails on Android). Detail: [HERMES-ON-TERMUX.md](HERMES-ON-TERMUX.md).

### 3. The native app

One activity. `LemuxActivity` (abstract, in `frontend/`) holds a stack of `Screen` objects and
two tabs: the chat side and Termux's terminal. `TermuxActivity` is patched to extend it and
implements the hooks (`ensureBootstrap`, session list, `openTerminalSettings`, ...). Launch flow
(`LemuxActivity.start`, around line 135): show a stored crash report if there is one, else
Welcome(INSTALL) if `Lemux.installed()` is false, Welcome(PROVIDER) if no provider key is set,
else Home.

| Class | What it does |
|---|---|
| `Lemux` | Constants (`PORT=8652`, `HOST`), paths, `environment()`, `run()` (shell with no TTY, streamed output), `ensureApiConfig()` (writes API server settings into `~/.hermes/.env`), `.env` read/write |
| `Gateway` | Singleton: states STOPPED/STARTING/READY/FAILED; `ensure()` runs `hermes gateway ensure` (or `restart --detach -y`) and polls `Hermes.healthy()` for up to 45 s; maps exit codes 3-7 to human messages |
| `Hermes` | HTTP client for the API: sessions, messages, jobs, approvals, stop, and `chat()` which returns an SSE `Stream`. Profile `default` is the bare base URL; any other profile is `/p/<profile>/` |
| `Runs` | In-flight chat turns keyed `profile/session`. The SSE stream lives here, not in a screen, because Hermes treats a dropped connection as an interrupt. Holds text, thinking, tool `Step`s, pending approval |
| `Agents` | Agents = Hermes profiles (default = Hermes itself; others under `~/.hermes/profiles/`). Look (shape, colour) lives in the app's SharedPreferences `lemux`. Providers list, per-agent `.env`, `hermes -p <id> ...` commands |
| `ModelSetup` | Pick provider, key, model. API-key providers write the agent's `.env`; sign-in providers hand off to the terminal where Hermes runs its own OAuth |
| `HomeScreen`, `ChatScreen`, `AgentScreen`, `CreateScreen`, `WelcomeScreen`, `FilesScreen`, `FileEditScreen`, `SettingsScreen`, `CrashScreen` | The pages |
| `Composer`, `SendView`, `MicView`, `WaveView`, `Dictation` | Message box, attach tray (photos, camera, files, agent files), voice to text |
| `Files`, `ImageViewer` | Attachments out (block `[Attached files]` appended to the message, history turns it back into chips); images and documents coming back; open/share via the FileProvider |
| `BotView`, `Shapes` | The 12 bot shapes, shared pill-eye face, breathing/glance/blink/hop animation; Motion switch in Settings |
| `Ui`, `Sheets`, `Screen`, `FlowLayout`, `MaxHeightScroll`, `Json` | Shared look, bottom sheets, helpers |
| `Crash` | Uncaught-exception handler writes `files/lemux-crash.txt`; next launch shows it with Copy and Share |

## Data on the phone

- `$PREFIX` = `/data/data/com.lmxlab/files/usr` (Termux bootstrap + `hermes-agent` deb, ~1 GB).
- `~/.hermes/` = default Hermes profile: `.env` (provider keys plus `API_SERVER_*`), `config.yaml`, sessions,
  `SOUL.md`, `MEMORY.md`, `USER.md`. Other agents: `~/.hermes/profiles/<name>/`.
- `API_SERVER_KEY` is random, kept if already 32+ characters. The API listens on loopback only.
- App-side only: agent look and settings in SharedPreferences `lemux`; crash report in `files/lemux-crash.txt`.

## Design language (pass 3, approved)

Near-black monochrome (`#0B0B0C` / `#161618` / `#1F1F22`, text `#F4F4F5`), white primary buttons,
Geist + Geist Mono. Colour comes only from each agent: bot, spinner, live time, unread dot.
12 bot shapes (blob, peak, egg, heart, moon, hex, block, pill, cloud, ghost, gem, drop) by 12
colours; Hermes itself is the cobalt blob. The Motion switch should follow Android's
remove-animations setting. The mockups (a design canvas artifact) are the reference; pass 2
(moss palette, Figtree, tab bar, agents rail) was rejected and must not be revived. Bot name
(for a future Lemux-own mascot name) is open: "mites" and "lares" were offered, none chosen.

## Hermit

Same code path minus `frontend/`: `apk/apk.env` builds `com.hermit` (spare terminal-only Termux
with the same `prefix/`). Its gateway default is port 8642; Lemux deliberately uses 8652 so both
apps and a stock Hermes can coexist.
