#!/bin/bash
# A small package that calls itself hermes-agent, to stand in for the 200 MB one on an emulator.
# Its `hermes` writes down what it was asked and does nothing; fake_hermes.py answers the API.
#   fake-deb.sh OUT.deb PKG
set -euo pipefail
out=$(realpath -m "$1") pkg=$2
dir=$(mktemp -d)
usr=$dir/data/data/$pkg/files/usr
mkdir -p "$dir/DEBIAN" "$usr/bin" "$usr/lib/hermes-agent"
printf 'Package: hermes-agent\nVersion: 0.0.1\nArchitecture: all\nMaintainer: Lemux checks <none@example.invalid>\nDescription: stand-in for Hermes\n' > "$dir/DEBIAN/control"
cat > "$usr/bin/hermes" <<SH
#!/data/data/$pkg/files/usr/bin/sh
echo "\$(date +%T) hermes \$*" >> "\$HOME/hermes-calls.log"
case "\$1" in serve) exec sleep 100000 ;; esac
SH
chmod 755 "$usr/bin/hermes"
# Enough bulk for the progress bar to move.
for i in $(seq 150); do head -c 400000 /dev/urandom > "$usr/lib/hermes-agent/part$i"; done
dpkg-deb --root-owner-group -Znone -b "$dir" "$out" >/dev/null
rm -rf "$dir"
