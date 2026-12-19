# Lemux

A Termux-based Android app that runs [Hermes Agent](https://github.com/NousResearch/hermes-agent)
natively, the Hermes sibling of Tenrex. Package `com.lmxlab`, so it installs beside Tenrex
and Termux.

## Status

There is no APK yet. What works, in an emulated arm64 prefix (not yet on a phone): Nous's
official aarch64 Termux build of Hermes installs through apt into `com.lmxlab`, retargeted
on the fly, and completes a real agent turn with a terminal tool call. Details and caveats
in [docs/HERMES-ON-TERMUX.md](docs/HERMES-ON-TERMUX.md).

Next: a Lemux bootstrap (Termux packages built or retargeted for `com.lmxlab`, with
`python3` and `git`), an APK from the Tenrex CI, then a phone test.

## Layout

| Path | What |
|---|---|
| `prefix/libexec/lmxlab/retarget.py` | Streaming `com.termux` to `com.lmxlab` rewrite for files, debs and whole trees |
| `prefix/etc/apt/apt.conf.d/99lmxlab-retarget` | apt hook that retargets every package before dpkg |
| `prefix/etc/apt/sources.list.d/hermes-agent.list`, `prefix/etc/apt/keyrings/hermes-agent.asc` | Nous's canary repo and its signing key |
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

`prefix` and `hermes` need root too if Docker does (they chown the prefix to uid 1000).
