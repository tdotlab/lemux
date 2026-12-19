# Lemux

Hermes Agent's sister app to Tenrex: a Termux-based Android app (`com.lmxlab`) with Hermes
running natively in its prefix. Read README.md first.

- How Hermes gets in, what's known upstream, emulation quirks: [docs/HERMES-ON-TERMUX.md](docs/HERMES-ON-TERMUX.md)
- Why things are the way they are: [docs/DECISIONS.md](docs/DECISIONS.md)
- Hermit, the interim APK (`com.hermit`): `apk/` and `.github/workflows/apk.yml`; inputs in
  `apk/apk.env`. Bump `LAB_VERSION` for every published APK.
- Files under `prefix/` install into `$PREFIX`; `apk/add-prefix.py` swaps `com.lmxlab` for the APK's package.
- Test in `test/emu/emu.sh` (Docker + qemu, no `--privileged`). Ask before adding
  capabilities or `--privileged`, and before installing anything on a phone.
- Keep personal details out; this repo may go public.
- Status and next steps live in the brain note `projects/Lemux.md` (tdotlab/brain).
