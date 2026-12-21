#!/usr/bin/env python3
"""Add this repo's prefix/ tree to a Termux bootstrap zip, for app package PKG.

    add-prefix.py BOOTSTRAP.zip PKG

A zip that doesn't exist yet is made with prefix/ alone in it: Lemux carries that one too, to lay
our files down again after an app update (lemux/Prefix.java).

prefix/ is written for com.lmxlab. For another package of the same length (com.hermit,
the spare terminal build) every "com.lmxlab" in a file is replaced by PKG and every
"lmxlab" in a file or path by the part after "com.", so the retarget hook, get-hermes and
the Hermes apt source all point at that app's own prefix. The zip is rewritten in place;
an entry the bootstrap already has is refused rather than overwritten.
"""
import os
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
PREFIX = os.path.join(HERE, "..", "prefix")
BASE = b"com.lmxlab"


def main(zip_path, pkg):
    if len(pkg) != len(BASE) or not pkg.startswith("com."):
        sys.exit("PKG must look like com.xxxxxx (10 characters), got %r" % pkg)
    leaf = pkg[4:]
    existing = set(zipfile.ZipFile(zip_path).namelist()) if os.path.exists(zip_path) else set()
    added = []
    with zipfile.ZipFile(zip_path, "a", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for root, _, names in os.walk(PREFIX):
            for name in sorted(names):
                if name == "lemux" and pkg.encode() != BASE:
                    continue  # the lemux command is only for the app of that name
                src = os.path.join(root, name)
                arc = os.path.relpath(src, PREFIX).replace(os.sep, "/").replace("lmxlab", leaf)
                if arc in existing:
                    sys.exit("the bootstrap already has %s" % arc)
                data = open(src, "rb").read()
                data = data.replace(BASE, pkg.encode()).replace(b"lmxlab", leaf.encode())
                info = zipfile.ZipInfo(arc, date_time=(2026, 1, 1, 0, 0, 0))
                info.external_attr = (0o100755 if os.access(src, os.X_OK) else 0o100644) << 16
                info.compress_type = zipfile.ZIP_DEFLATED
                z.writestr(info, data)
                added.append(arc)
    for arc in added:
        print("added", arc)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(*sys.argv[1:])
