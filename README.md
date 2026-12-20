# Lemux

A Termux-based Android app that runs [Hermes Agent](https://github.com/NousResearch/hermes-agent)
natively, the Hermes sibling of Tenrex. Package `com.lmxlab`, so it installs beside Tenrex
and Termux.

## Status

**Lemux 0.3.0** is the real app so far: Hermes ships inside the APK and installs itself on
first launch with no download; every Hermes setup step (provider, sign-in, API key, model) is a
native screen driven through Hermes's own backend (`hermes serve`), never the terminal. Then
native chat over Hermes's local API (127.0.0.1:8652), agents with editable SOUL, MEMORY and USER
files, voice to text, photo and file attachments, a Files view, animated bots (with a Motion
switch) and the terminal as a second tab. It compiles, passes lint and the Robolectric tests.
[`lemux-0.2.1`](https://github.com/tdotlab/lemux/releases/tag/lemux-0.2.1) is the launch-crash fix
on the old flow. **No Lemux build has been on a phone yet.** Full state and next
steps: [docs/STATUS.md](docs/STATUS.md). How it is put together: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

Also here:

**Hermit** (`com.hermit`, app name Hermit) is a spare, terminal-only build: Termux with
Hermes one command away. It has a different package and name from Lemux on purpose, so it
stays installed when the real app arrives. `.github/workflows/apk.yml` builds it (arm64) from
Tenrex's published bootstrap; on first launch it offers to install Hermes (`get-hermes`,
about 200 MB). The whole path, bootstrap to a running `hermes`, passes in emulation, and on
2026-12-20 the first build (`hermit-0.1.0`) passed on a real arm64 phone: Hermes 0.23.6
canary started in the app and answered a chat turn through the Nous provider.
Its gateway could not add Telegram (Hermes compiles every native dependency on Android);
`hermit-0.1.1` adds `hermes-extra` and installs Telegram support with Hermes.

**Hermes under any app package**: Nous's official aarch64 Termux build installs through apt,
retargeted on the fly, and completes a real agent turn with a terminal tool call (emulated).
Details and caveats in [docs/HERMES-ON-TERMUX.md](docs/HERMES-ON-TERMUX.md).

Next: Lemux 0.3.0 on a real phone, then tool calls there (terminal, Node, ffmpeg). Plan: [docs/ROADMAP.md](docs/ROADMAP.md).

## Documentation

| Doc | What |
|---|---|
| [docs/STATUS.md](docs/STATUS.md) | What exists, what is verified on which hardware, what is next |
| [docs/ROADMAP.md](docs/ROADMAP.md) | The "no seams" plan and what is dropped |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Layers, classes, data on the phone, design language |
| [docs/DECISIONS.md](docs/DECISIONS.md) | Why things are the way they are |
| [docs/BUILD-AND-CI.md](docs/BUILD-AND-CI.md) | Publish an APK, the workflow, the bootstrap, local builds |
| [docs/GOTCHAS.md](docs/GOTCHAS.md) | Traps that already cost time |
| [docs/FRONTEND.md](docs/FRONTEND.md), [docs/TESTING.md](docs/TESTING.md), [docs/HERMES-ON-TERMUX.md](docs/HERMES-ON-TERMUX.md) | Native side, tests, Hermes under a renamed Termux |

## Layout

| Path | What |
|---|---|
| `prefix/libexec/lmxlab/retarget.py` | Streaming `com.termux` to `com.lmxlab` rewrite for files, debs and whole trees |
| `prefix/etc/apt/apt.conf.d/99lmxlab-retarget` | apt hook that retargets every package before dpkg |
| `prefix/etc/apt/sources.list.d/hermes-agent.list`, `prefix/etc/apt/keyrings/hermes-agent.asc` | Nous's canary repo and its signing key |
| `prefix/bin/get-hermes`, `prefix/etc/profile.d/99-get-hermes.sh` | First-run Hermes install and the login prompt that offers it |
| `prefix/bin/hermes-extra` | Adds a gateway extra (telegram, slack, ...) to Hermes's venv without compiling; see HERMES-ON-TERMUX |
| `frontend/` | Lemux's native screens (Java) and the patchers that fold them into TermuxActivity; see docs/FRONTEND.md |
| `apk/` | APK assembly: bootstrap rename and fixes, `prefix/` merge, Termux app build. Inputs: `apk/lemux.env` (Lemux, icon in `apk/res-lemux`), `apk/apk.env` (Hermit, icon in `apk/res`) |
| `.github/workflows/apk.yml` | CI: push builds Lemux as an artifact (when storage allows); a manual run builds the chosen env file and publishes a prerelease |
| `test/emu/emu.sh` | Emulated arm64 `com.lmxlab` prefix in Docker, Hermes install, smoke test |
| `test/mockllm.py` | OpenAI-compatible stub model for the smoke test |

## Try it

On an x86-64 Linux host with Docker and Python 3:

```sh
sudo test/emu/emu.sh host       # once per boot: qemu-aarch64 binfmt
test/emu/emu.sh prefix          # ./emu-data/com.lmxlab
test/emu/emu.sh up
test/emu/emu.sh hermes          # python3, git, hermes-agent via apt + hook
test/emu/emu.sh smoke           # prints SMOKE PASS
test/emu/emu.sh down
```

To test an APK's bootstrap instead, build the zip the way the workflow does, then
`LMX_PKG=com.hermit test/emu/emu.sh boot ZIP`, `up`, `get`.

`prefix` and `hermes` need root too if Docker does (they chown the prefix to uid 1000).

## License

GPLv3 (see [LICENSE](LICENSE)), because the app is a Termux fork. Bundled third-party
software (Termux packages, Hermes Agent under MIT, the Geist fonts under OFL) and where its
source lives are listed in [NOTICE](NOTICE). Lemux is independent of Nous Research and the
Termux project.
