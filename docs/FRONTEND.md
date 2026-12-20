# Lemux front end

`frontend/` is the native Android side of Lemux: plain Java views (no Compose, no XML
layouts), Java 8, using only what termux-app already ships (AndroidX, RecyclerView,
Markwon). `apk/build-app.sh` copies it into the termux-app checkout when `FRONT` is set,
then runs the two patchers before the package rename, so the sources keep `com.termux`
names and come out as `com.lmxlab`.

## Shape

One activity. `patch-termux.py` makes `TermuxActivity` extend `lemux/LemuxActivity`, moves
Termux's own layout (terminal and extra keys) into a second tab, removes Termux's back
handling and session drawer, and gives the terminal the app's colours, a 9dp font and a
one-row extra-keys bar. Every anchor is asserted, so an upstream change fails the build
instead of half-patching. `patch-manifest.py` adds `RECORD_AUDIO` (dictation) and a
FileProvider (`<pkg>.fileprovider`, `res/xml/lmxlab_file_paths.xml`) for opening, sharing
and camera capture.

`LemuxActivity` keeps a stack of `Screen`s: Welcome (first run: installs the Hermes that ships in the APK, then provider setup),
Chat (the Home root screen for the chosen Home agent's main chat, with a left `ChatDrawer` holding side chats, agent switcher, and quick surfaces; tappable header sheet to switch agents or change Home; compact composer model pill opening a grouped per-chat model picker; mid-turn steering, slash commands, expandable tool output), Agent (one agent's page: SOUL/MEMORY/USER cards, model/provider, skills, inline `Cron`, `Artifacts`, channels, approvals), Create (new agent or edit its name and look), Files (`System` with expandable folder dropdowns, `Browse` explorer with secret guard, and `Artifacts` library), FileEdit (with Share), Channels (native messaging gateway setup via `Backend`), Skills (`Installed` toggles + Skills Hub `Discover`), Routines (`Cron` full manager + run outputs), and Settings (Home agent, default model, providers, native terminal controls, in-app Hermes updates, and telemetry switch). `HomeScreen` stays in place for shared chat title/rename/delete helpers. `Ui`, `Sheets` and `Screen` hold the shared look; `BotView`/`Shapes` draw the animated bots (Motion switch in Settings, and off when the system animator scale is 0).

All stock Termux `SettingsActivity` entry points are patched to open Lemux's `SettingsScreen` instead.

## Talking to Hermes

Hermes's own API server, not the CLI. `Lemux.ensureApiConfig` writes `API_SERVER_ENABLED`,
`API_SERVER_HOST=127.0.0.1`, `API_SERVER_PORT=8652`, `GATEWAY_MULTIPLEX_PROFILES=true` and a random `API_SERVER_KEY` (kept if
already 32+ characters) into `~/.hermes/.env`, and provisions a distinct `API_SERVER_KEY` in each named profile's `.env` (`ensureProfileApiKey`). `Gateway` starts it with
`hermes gateway ensure`. Hermit uses 8642 and its own prefix, so both apps run at once.
`Hermes` is the HTTP client (per-profile Bearer key via `Lemux.apiKey(profile)`); other agents are Hermes profiles reached under
`/p/<profile>/`. Chat streams (SSE) live in `Runs`, not in screens, because Hermes treats a
dropped connection as an interrupt: leaving a chat must not stop its turn.

Setup is the other channel. `Backend` starts `hermes serve` (Hermes Desktop's headless
backend) on 127.0.0.1:8653 with a private session token and `ModelSetup` drives it: OAuth
sign-ins (device code shown as a big code plus Open; PKCE opens the browser and takes the
pasted code), key validation and storage, the model list, model selection. Nothing about a
provider is hard-coded beyond the short list on the Welcome screen; the full list comes from
`/api/providers/oauth` and `/api/model/options`.

Only the default Hermes profile ships; more agents are made in the app (`Agents.create`,
`hermes profile create --clone`).

## Building and checking locally

The CI path is `.github/workflows/apk.yml` with `apk/lemux.env`. For a local compile, run
`apk/build-app.sh` in `ghcr.io/termux/package-builder` (unprivileged) with `PKG=com.lmxlab
NAME=Lemux FRONT=<frontend dir> RES=<apk/res-lemux>`; any zip works as `BOOTSTRAP` for a
compile-only check. `:app:lintDebug` catches calls above minSdk 21. Behind a TLS proxy the
container needs the proxy CA in a Java truststore, and Maven Central may return 429:
an init script pointing it at `maven-central.storage-download.googleapis.com` helps.
