# Roadmap

The goal for Lemux, in the maintainer's words: **no seams**. Hermes preinstalled, all setup native,
nothing that sends the user to a terminal for routine things. Hermes itself may be patched or
rewritten to get there. Order below is the intended order, not a promise.

## Done in 0.3.0 – 0.5.0

- **0.3.0**: Hermes inside the APK (asset + `dpkg -i`), and every provider, sign-in, key and model choice as native UI through `hermes serve`.
- **0.4.0**: Fixed the `Composer` spacer height bug; cohesive chat with `ChatDrawer`, primary vs. side chats, branch/fork, start-fresh rotation, mid-turn steering, slash commands; native `FilesScreen` (`Browse` explorer + secret guard), `ChannelsScreen`, `SkillsScreen` (with Skills Hub and macOS/iOS section collapsed), `RoutinesScreen`; removed stock Termux `SettingsActivity` seam; native terminal text size & keep-screen-on; native `Check for updates` (apt); telemetry pre-settlement (`offer_version: 2`); faster startup/gateway handoff.
- **0.5.0**: Fixed secondary-agent `API_SERVER_KEY` provisioning & per-profile Bearer auth (401 bug), terminal session multiplication + eager first-launch `Terminal 1` + `.hushlogin`, camera `FileProvider` `/data/data` path mismatch, and post-permission dictation timer; added grouped deduplicated per-chat model picker pill in the composer; made the main chat Home (configurable at top header or Settings) with side chats isolated in `ChatDrawer`; added expandable `System` file-tree dropdowns + dedicated `Artifacts` tab; surfaced `Cron` inline in the agent profile; completed a full seamlessness pass (opaque push transitions, friendlier copy).

## Now: prove 0.5.0 on a phone

Walk Lemux 0.5.0 on an arm64 phone: secondary agent creation/chat, terminal reattach, grouped per-chat model picker, camera capture, Home main chat + sidebar navigation, System file dropdowns, `Artifacts`, inline `Cron` in profile, `Channels`, and `Skills`. Collect crash reports (`files/lemux-crash.txt`). Details in [STATUS.md](STATUS.md).

## Next: polish and smaller seams

- **Update notification & extra-package check**: check for newer Hermes canary automatically and verify what an apt upgrade does to `hermes-extra` packages.
- **Terminal long-press menu**: replace remaining stock Termux context-menu dialogs (Styling, Help) with native Lemux sheets where useful.
- **APK size**: the bundled deb adds ~205 MB and the APK copy stays on the phone after install. If that hurts, split it out (asset pack or a second "Hermes payload" APK) rather than going back to a download.
- **Phone-power permissions** (Off / Ask / Allow for camera, location, files, notifications and similar): proposed, not reviewed by the maintainer. Needs a design pass before any code.
- **Android `audio` / `voice` polish**: evaluate Hermes's local/remote STT & TTS routes alongside Android's `SpeechRecognizer`.

## Later: own the stack

- Patch or fork Hermes where its Android story is weak (psutil/`ANDROID_API_LEVEL`, lazy dependency install, the gateway watchdog under Android). Fork only when a patch cannot go upstream; Nous's Termux lane is a frozen canary.
- Fallback if Nous stops publishing the Termux `.deb`: build Hermes from `scripts/termux/` in CI.
- Fix the bootstrap recipe (`codex-logged-in-armv7`) so the APK-side workaround in `fix-bootstrap.py` goes away; then rebuild for `com.lmxlab` natively instead of renaming.
- Release signing and a real release channel (everything is debug-signed prereleases today).
- A bot name and mascot decision ("mites", "lares" were offered; open).
- Public repo: LICENSE (GPLv3, as Termux) and NOTICE are in; a README written for strangers is still to do.

## Explicitly dropped

From the earlier "Muse" app narration, the maintainer's verdicts still hold: no mail client, browser optional, no Feed/Ideas/Spaces. Tapping an agent must not open a random chat. Seeing all agents must not need settings. The pass 2 look (moss palette, Figtree, tab bar, agents rail) is rejected; do not revive it.
