# Lemux

Hermes Agent's sister app to Tenrex: a Termux-based Android app (`com.lmxlab`) with Hermes
running natively in its prefix. Read README.md first.

- How Hermes gets in, what's known upstream, emulation quirks: [docs/HERMES-ON-TERMUX.md](docs/HERMES-ON-TERMUX.md)
- Why things are the way they are: [docs/DECISIONS.md](docs/DECISIONS.md)
- Files under `prefix/` install into `$PREFIX` (`/data/data/com.lmxlab/files/usr`).
- Test in `test/emu/emu.sh` (Docker + qemu, no `--privileged`). Ask before adding
  capabilities or `--privileged`, and before installing anything on a phone.
- Keep personal details out; this repo may go public.
- Status and next steps live in the brain note `projects/Lemux.md` (tdotlab/brain).
