#!/bin/bash
# Emulated arm64 Lemux prefix on an x86-64 Linux host: Docker runs the official
# termux/termux-docker:aarch64 image under qemu-user (binfmt), with an app prefix in place of
# the image's com.termux, which is hidden. The prefix is either the image's own, retargeted to
# com.lmxlab (prefix), or an app bootstrap zip unpacked the way the app does it (boot).
# No --privileged anywhere. See docs/HERMES-ON-TERMUX.md for what this does and doesn't prove.
#
#   sudo test/emu/emu.sh host      register qemu-aarch64 with binfmt_misc (F flag)
#   test/emu/emu.sh prefix         build $LMX_DIR/com.lmxlab from the image
#   test/emu/emu.sh boot ZIP       build $LMX_DIR/$LMX_PKG from a bootstrap zip (apk/add-prefix.py)
#   test/emu/emu.sh up             start container $LMX_NAME with it mounted
#   test/emu/emu.sh sh 'CMD'       run CMD as the app user inside
#   test/emu/emu.sh hermes         install python3, git and hermes-agent through apt + the retarget hook
#   test/emu/emu.sh get            run get-hermes (for a boot prefix, which has python3 and git)
#   test/emu/emu.sh smoke          one real agent turn against test/mockllm.py
#   test/emu/emu.sh down           remove the container (the prefix dir stays)
#
# Environment: LMX_PKG (default com.lmxlab; prefix and hermes need that one), LMX_DIR
# (default ./emu-data), LMX_NAME (default lmx), LMX_CA (extra CA
# bundle to trust, for hosts behind a TLS-intercepting proxy). http(s)_proxy pass through.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
REPO=$(cd "$HERE/../.." && pwd)
IMAGE=termux/termux-docker:aarch64
DIR=$(mkdir -p "${LMX_DIR:-$PWD/emu-data}" && cd "${LMX_DIR:-$PWD/emu-data}" && pwd)
NAME=${LMX_NAME:-lmx}
PKG=${LMX_PKG:-com.lmxlab}
P=/data/data/$PKG/files
ROOT=$DIR/$PKG

in_lmx() {
	local env=(-e PATH=$P/usr/bin -e PREFIX=$P/usr -e HOME=$P/home -e TMPDIR=$P/usr/tmp
		-e LD_LIBRARY_PATH= -e SSL_CERT_FILE=$P/usr/etc/tls/cert.pem
		-e TERMUX_VERSION=0.118.0 -e TERMUX_APP__PACKAGE_NAME=$PKG
		-e NO_PROXY=127.0.0.1,localhost -e no_proxy=127.0.0.1,localhost)
	for v in http_proxy https_proxy HTTP_PROXY HTTPS_PROXY; do
		if [ -n "${!v:-}" ]; then env+=(-e "$v=${!v}"); fi
	done
	docker exec -u 1000:1000 "${env[@]}" -w $P/home "$NAME" $P/usr/bin/bash -lc "umask 077; $*"
}

case "${1:-}" in
host)
	command -v qemu-aarch64-static >/dev/null || apt-get install -y qemu-user-static
	mountpoint -q /proc/sys/fs/binfmt_misc || mount -t binfmt_misc binfmt_misc /proc/sys/fs/binfmt_misc
	if [ ! -e /proc/sys/fs/binfmt_misc/qemu-aarch64 ]; then
		# F: the kernel opens the interpreter now, so it works inside containers too.
		echo ':qemu-aarch64:M::\x7fELF\x02\x01\x01\x00\x00\x00\x00\x00\x00\x00\x00\x00\x02\x00\xb7\x00:\xff\xff\xff\xff\xff\xff\xff\x00\xff\xff\xff\xff\xff\xff\xff\xff\xfe\xff\xff\xff:/usr/bin/qemu-aarch64-static:OCF' \
			>/proc/sys/fs/binfmt_misc/register
	fi
	grep -E '^(enabled|interpreter|flags)' /proc/sys/fs/binfmt_misc/qemu-aarch64
	;;
prefix)
	if [ -e "$ROOT" ]; then echo "$ROOT exists; remove it first" >&2; exit 1; fi
	cid=$(docker create --platform linux/arm64 $IMAGE)
	docker cp "$cid:/data/data/com.termux" "$DIR/"
	docker rm "$cid" >/dev/null
	mv "$DIR/com.termux" "$ROOT"
	python3 "$REPO/prefix/libexec/lmxlab/retarget.py" --tree "$ROOT"
	cp -r "$REPO/prefix/." "$ROOT/files/usr/"
	if [ -n "${LMX_CA:-}" ]; then cat "$LMX_CA" >>"$ROOT/files/usr/etc/tls/cert.pem"; fi
	# packages-cf.termux.dev has served half-synced files; the origin is steadier.
	echo 'deb https://packages.termux.dev/apt/termux-main stable main' >"$ROOT/files/usr/etc/apt/sources.list"
	chown -R 1000:1000 "$ROOT"
	;;
boot)
	if [ -e "$ROOT" ]; then echo "$ROOT exists; remove it first" >&2; exit 1; fi
	# What TermuxInstaller does: unpack, make the links in SYMLINKS.txt, mark programs executable.
	python3 - "${2:?bootstrap zip}" "$ROOT/files/usr" <<'PY'
import os, sys, zipfile
z, usr = zipfile.ZipFile(sys.argv[1]), sys.argv[2]
links = []
for info in z.infolist():
    if info.is_dir():
        os.makedirs(os.path.join(usr, info.filename), exist_ok=True)
        continue
    if info.filename == "SYMLINKS.txt":
        links = [l.split("\u2190") for l in z.read(info).decode().splitlines() if l]
        continue
    path = os.path.join(usr, info.filename)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    open(path, "wb").write(z.read(info))
    n = info.filename
    if n.startswith(("bin/", "libexec", "lib/apt/apt-helper", "lib/apt/methods")):
        os.chmod(path, 0o700)
for target, link in links:
    link = os.path.join(usr, link)
    os.makedirs(os.path.dirname(link), exist_ok=True)
    os.symlink(target, link)
print(len(z.infolist()), "entries,", len(links), "links")
PY
	mkdir -p "$ROOT/files/home" "$ROOT/cache"
	# Only for the container: /system points at the image's Android stubs, kept in the prefix.
	mkdir -p "$ROOT/files/usr/opt"
	cid=$(docker create --platform linux/arm64 $IMAGE)
	docker cp "$cid:/data/data/com.termux/files/usr/opt/aosp" "$ROOT/files/usr/opt/aosp"
	docker rm "$cid" >/dev/null
	if [ -n "${LMX_CA:-}" ]; then cat "$LMX_CA" >>"$ROOT/files/usr/etc/tls/cert.pem"; fi
	chown -R 1000:1000 "$ROOT"
	;;
up)
	docker run -d --name "$NAME" --network host --platform linux/arm64 \
		-v "$ROOT:/data/data/$PKG" $IMAGE sleep infinity >/dev/null
	sleep 2
	# /system points into the prefix (opt/aosp); hide com.termux so nothing can fall back to it.
	docker exec -u 0 -w / "$NAME" /system/bin/sh -c \
		"/system/bin/ln -sfn data/data/$PKG/files/usr/opt/aosp /system && /system/bin/mv /data/data/com.termux /data/data/zz.hidden"
	in_lmx 'echo "$PREFIX $(uname -m)"; ls /data/data/com.termux 2>&1 | head -1'
	;;
sh)
	shift
	in_lmx "$*"
	;;
hermes)
	# The hook needs python3 in the prefix, so python itself goes in by hand once:
	# download, retarget on the host, dpkg. A Lemux bootstrap ships python3 instead.
	in_lmx 'apt-get update && apt-get install -y --no-install-recommends --download-only python'
	python3 "$REPO/prefix/libexec/lmxlab/retarget.py" --deb "$ROOT"/cache/apt/archives/*.deb
	chown -R 1000:1000 "$ROOT/cache"
	# One dpkg run can trip on pre-depends (libcrypt needs the openssl it is unpacking), so retry.
	in_lmx 'cd /data/data/com.lmxlab/cache/apt/archives && for i in 1 2 3; do dpkg -i *.deb >/dev/null && break; done; rm -f *.deb; python3 --version'
	in_lmx 'apt-get install -y git hermes-agent 2>&1 | grep -E "^(retarget|lmxlab|Setting up|E:)"; hermes --version | head -4'
	;;
get)
	in_lmx 'get-hermes 2>&1 | grep -E "^(retarget|hermit|lmxlab|Setting up|E:|Hermes)"; hermes --version | head -4'
	;;
smoke)
	port=18777
	log=$DIR/mockllm.log
	python3 "$REPO/test/mockllm.py" $port "$log" &
	mock=$!
	trap 'kill $mock' EXIT
	sleep 1
	out=$(in_lmx "hermes-agent --query 'run the smoke command' --base-url http://127.0.0.1:$port/v1 --api-key mock --model mock-1 --max-turns 3 --enabled-toolsets terminal 2>&1; cat lemux-proof.txt" || true)
	echo "$out" | tail -15
	if echo "$out" | grep -q 'MOCK-DONE' && echo "$out" | grep -q "$P/usr" && echo "$out" | grep -q '^lemux-ok'; then
		echo "SMOKE PASS"
	else
		echo "SMOKE FAIL" >&2
		exit 1
	fi
	;;
down)
	docker rm -f "$NAME" >/dev/null
	;;
*)
	sed -n '2,21p' "$0"
	exit 2
	;;
esac
