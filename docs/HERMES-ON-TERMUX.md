# Hermes on arm64 Termux

What we know about running Nous Research's Hermes Agent natively in a Termux-style
prefix, and how Lemux gets it under `com.lmxlab`. Checked 2026-12-19 against Hermes
`0.23.6~canary.20261204T064749Z` in an emulated arm64 prefix (see "Testing without a
phone"). First real-phone pass 2026-12-20, below.

## Upstream state

Nous builds an aarch64 Termux `.deb` from `scripts/termux/` in
[hermes-agent](https://github.com/NousResearch/hermes-agent). Their install page carries a
"Termux is currently broken" banner. As of 2026-12-19 that is mostly a publishing problem:
the stable channel was never published, canary builds failed when the lane moved to a
Node version Termux doesn't ship, and the Termux lane was then switched off on canary
(issue #145354, PR 165806). So the canary repo is frozen at the 2026-12-04 build.

The canary build itself works. Under `com.termux` it installs through apt, `hermes
--version` runs, and `hermes doctor` reports only setup items (no `.env`, no API keys,
optional extras like browser, discord, image generation).

Open upstream issues worth watching: `hermes pm repair/update` on Termux (#142997,
#132150, #125503, #141465, #159592), psutil and `ANDROID_API_LEVEL` (#70142), gateway
restart without systemd (#29603), the TUI on Termux (#159717). Already fixed upstream:
`os.link` (#158513, #158670), an `LD_LIBRARY_PATH` leak (#158261), libpython staging
(PR 161337).

## The canary package

| | |
|---|---|
| apt line | `deb [signed-by=$PREFIX/etc/apt/keyrings/hermes-agent.asc] https://hermes-assets.nousresearch.com/releases/termux/canary hermes-canary main` |
| key | `https://hermes-assets.nousresearch.com/releases/termux/canary/key.asc`, ed25519, fingerprint `C572 B5FD D1A2 9CCF A9A9 12B6 840B 0848 E139 156D` (copy in `prefix/etc/apt/keyrings/`) |
| package | `hermes-agent`, aarch64 only, 197 MB download, 870 MB installed, no Depends |
| layout | everything under `$PREFIX/lib/hermes-agent/`: `app`, `venv`, `tools/{python,node,npm,uv,ripgrep,ffmpeg}`, `runtime-libs`, `pm-runtime`, `manifest.json` (target `linux-arm64-bionic`) |
| maintainer scripts | `postinst` links `hermes`, `hermes-agent`, `hermes-acp` into `$PREFIX/bin`; `prerm` removes them |

It bundles its own Python 3.14, Node and ffmpeg, so it needs almost nothing from the
prefix. Every path inside is `/data/data/com.termux/...`: 43,342 occurrences across
41,192 entries.

## Getting it under com.lmxlab

Android gives each app its own `/data/data/<package>`, and Lemux is `com.lmxlab` so it can
sit beside Tenrex and real Termux. The Hermes deb only knows `com.termux`. Lemux fixes that
the way Tenrex does: `com.termux` and `com.lmxlab` are the same length, so a byte-for-byte
swap keeps ELF string tables, offsets and checksums of everything else intact.

`prefix/libexec/lmxlab/retarget.py` does the swap. It differs from Tenrex's `cdxlab`
version in one way that matters here: it streams. Tenrex holds a whole package in memory,
which for this deb means about 1.8 GB, more than a phone can spare. The Lemux version
reads the tar stream member by member and writes the new archive to a temp file beside the
original (gzip level 1, deterministic output). On the host the Hermes deb takes 28 s with
a 221 MB peak; under qemu emulation about 4.5 minutes.

`prefix/etc/apt/apt.conf.d/99lmxlab-retarget` runs it as apt's `Pre-Install-Pkgs` hook, so
every package apt downloads is retargeted before dpkg sees it. That is also the update
path: `hermes update` refuses on an apt install and says to run `pkg upgrade
hermes-agent`, so Hermes's own updater never fetches a `com.termux` build behind our back.

The match is `com\.termux` not followed by `.`, `:`, a letter, digit or `_`, so
`com.termux.api` and similar Java package names stay put.

## What the Lemux bootstrap has to include

`python3`, because the hook is Python. Without it the hook prints a warning and lets the
package through un-retargeted. `git`, because Hermes's default `hermes-mobile-app-connector`
plugin clones with it. Both are plain Termux packages, retargeted like everything else.

## Lemux: Hermes inside the APK

Lemux does not download Hermes. CI retargets the pinned deb once (the same `retarget.py`, run with
`--deb`), re-xz's it and stores it in the APK as `assets/hermes-agent.deb`; first launch copies it to
`$PREFIX/tmp` and runs `dpkg -i` (`Lemux.installBundled`). The deb has no Depends and its postinst only
makes the three `$PREFIX/bin` symlinks, so nothing else is needed. If that fails, the Welcome screen
runs `get-hermes` below. Upgrades go through apt and the hook either way.

## Hermit: the first-run install

Hermit's bootstrap is Tenrex's, renamed to `com.hermit`, with `prefix/` added
(`apk/add-prefix.py` swaps `com.lmxlab` and `lmxlab` for the target). It already has `python3`
and `git`. On the first interactive login `99-get-hermes.sh` asks whether to install Hermes;
`get-hermes` runs `apt-get install hermes-agent`, and the hook retargets the deb on the way
in. Saying no, or a failed install, leaves the command there to run later.

Under emulation, the first-launch second stage takes about 5 minutes and `get-hermes` about
8 (most of it the retarget under qemu); a phone should be much faster. The Tenrex bootstrap
needed two fixes first, see [DECISIONS.md](DECISIONS.md). One caveat: if apt ever upgrades
`termux-am`, the hook swaps the name in its dex but
doesn't recompute the checksums the way `apk/rename-bootstrap.py` does, so `am` could break.

## Gateway extras: `hermes-extra`

Hermes installs a messaging platform's packages lazily, at gateway start or in `hermes setup`.
On Android that path is broken: it re-syncs the whole dependency set into a fresh environment,
PyPI has no phone wheels for pillow-heif, cryptography, cffi, pydantic-core, jiter, watchfiles,
httptools or psutil, and uv tries to compile them all. With no compiler it fails on the first
one; even with `pkg install libheif clang rust` and `C_INCLUDE_PATH`/`CC` set it still fails
(found on the phone 2026-12-20, Telegram). The packaged venv already has every one of those,
prebuilt by Nous.

`prefix/bin/hermes-extra NAME...` installs only the extra's own packages into the packaged venv
with Hermes's bundled uv (`lib/hermes-agent/tools/uv$PREFIX/bin/uv`), reads the pins from the
installed `pyproject.toml`, holds every installed package at its version, and turns optional C
speedups off (`TORNADO_EXTENSION=0`, `AIOHTTP_NO_EXTENSIONS=1`, ...). Discord's `[voice]` is
dropped because PyNaCl compiles. Once the package imports, the gateway's own check passes and it
never starts the rebuild. `get-hermes` runs `hermes-extra telegram` after installing Hermes.
Checked in emulation: `telegram` and `slack` install and the Telegram adapter's
`telegram_deps_present()` returns True. A `hermes update` that re-syncs may need it rerun.

## Testing without a phone

`test/emu/emu.sh` runs the official `termux/termux-docker:aarch64` image under qemu-user on
an x86-64 Linux host, copies its `com.termux` prefix out, retargets it to `com.lmxlab`, and
hides the original so nothing can fall back to it. Steps: `host` (root, once), `prefix`,
`up`, `hermes`, `smoke`, `down`. For an APK bootstrap zip, `boot ZIP` unpacks it the way the
app does (with `LMX_PKG` set to its package), and `get` runs `get-hermes` in it. `smoke` runs one real agent turn against
`test/mockllm.py`: the model asks for a terminal tool call, Hermes runs it in the prefix,
and the reply quotes the result (`aarch64`, `/data/data/com.lmxlab/files/usr`, a proof
file). A full run from nothing takes about 20 minutes.

Two things that don't work, so nobody retries them: proot with qemu 8.2 fails (it doesn't
translate `faccessat2`), and `multiarch/qemu-user-static` needs `--privileged`. Registering
binfmt by hand with the `F` flag needs root on the host but nothing special in Docker.

Emulation is slow enough to trip Hermes's timers, none of which should matter on a phone.
The gateway takes about 4 minutes to start, and its loop watchdog kills it after 3 missed
10 s probes. `gateway.loop_watchdog_probe_timeout_s` and `gateway.loop_watchdog_max_strikes`
in `config.yaml` fix that. `hermes -z` also gives up on the gateway's websocket after 10 s
(`open_timeout` in `hermes_cli/gateway_client.py`, not configurable); `hermes-agent --query`
runs in-process and avoids it. With both raised, `hermes -z ... --yolo` passed too.

## On a real phone

2026-12-20: Hermit 0.1.0 (`com.hermit`) on an arm64 phone. Hermes
`0.23.6+canary.20261204T064749Z` started its interactive CLI in the app, with the Nous
provider and `solar-mini-4-5:free`, and answered a chat turn in 5.5 s.
Source: a screenshot from the maintainer. Not yet exercised there:
tool calls (terminal, code execution, browser), the bundled Node and ffmpeg, the gateway
watchdog that emulation tripped.

## Still unknown

Whether the bundled Node and
ffmpeg run under Android's seccomp and W^X rules (they run under qemu, which is more
forgiving). What happens on the first canary or stable update after 2026-12-04.
