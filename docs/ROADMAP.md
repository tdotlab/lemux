# Roadmap

The goal for Lemux, in the maintainer's words: **no seams**. Hermes preinstalled, all setup native,
nothing that sends the user to a terminal for routine things. Hermes itself may be patched or
rewritten to get there. Order below is the intended order, not a promise.

## Now: prove it on a phone

Lemux 0.3.0 on an arm64 phone: first-run flow, a chat turn, a tool call, an approval card, a file
attachment, voice to text. Collect crash reports (`files/lemux-crash.txt`, shown on next launch).
Details in [STATUS.md](STATUS.md).

## Next: remove the seams we already know about

Done in 0.3.0: Hermes inside the APK (asset + `dpkg -i`), and every provider, sign-in, key and model
choice as native UI through `hermes serve`. What still sends the user to the terminal, all in
`AgentScreen.java`:

- **Messaging gateways (Telegram, Slack, Discord, ...).** The row runs `hermes gateway setup` in the terminal (line ~113). `hermes serve` already has the endpoints (`hermes_cli/web_server.py` messaging routes; Hermes Desktop uses them): list platforms, save tokens, pairing, start/stop. Build a native screen on `Backend`, and run `hermes-extra NAME` for the platform's Python extra.
- **Skills and cron jobs.** "Browse" and "List" open `skills list` / `cron list` in the terminal (lines ~289, ~348). The backend has skills and cron routes too; make them native lists with toggles.
- **Updates.** Hermes updates through `apt` and the retarget hook (`get-hermes`'s path); the bundled deb only covers first install. Surface "update available" and run it from Settings. Check what an upgrade does to the hermes-extra packages.
- **APK size.** The bundled deb adds ~205 MB and the APK copy stays on the phone after install. If that hurts, split it out (Play-style asset pack or a second "Hermes payload" APK) rather than going back to a download.
- **Phone-power permissions** (Off / Ask / Allow for camera, location, files, notifications and similar): proposed, not reviewed by the maintainer. Needs a design pass before any code.
- **Welcome and Fresh boards** from the mockups: provider pick, a one-agent home with a dismissible "make another agent" card (the dismiss X exists).

## Later: own the stack

- Patch or fork Hermes where its Android story is weak (psutil/`ANDROID_API_LEVEL`, lazy dependency install, the gateway watchdog under Android). Fork only when a patch cannot go upstream; Nous's Termux lane is a frozen canary.
- Fallback if Nous stops publishing the Termux `.deb`: build Hermes from `scripts/termux/` in CI.
- Fix the bootstrap recipe (`codex-logged-in-armv7`) so the APK-side workaround in `fix-bootstrap.py` goes away; then rebuild for `com.lmxlab` natively instead of renaming.
- Release signing and a real release channel (everything is debug-signed prereleases today).
- A bot name and mascot decision ("mites", "lares" were offered; open).
- Public repo: LICENSE (GPLv3, as Termux) and NOTICE are in; a README written for strangers is still to do.

## Explicitly dropped

From the earlier "Muse" app narration, the maintainer's verdicts still hold: no mail client, browser optional, no
Feed/Ideas/Spaces. Tapping an agent must not open a random chat. Seeing all agents must not need
settings. The pass 2 look (moss palette, Figtree, tab bar, agents rail) is rejected; do not revive it.

## Models for the work (project instruction asks for a recommendation)

Phone-test triage and small fixes: Sonnet, high (cheap, the feedback loop is the cost). Native
gateway/skills/cron screens on `hermes serve`: Sonnet, high (the pattern exists in `ModelSetup`). Hermes
patching and anything that breaks the bundled install: Opus, high (cross-cutting, Android + Python).
Docs refreshes and doc-only commits: Haiku or Sonnet. For Codex: Sol for build/CI debugging, Luna
for small edits.
