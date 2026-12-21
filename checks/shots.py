#!/usr/bin/env python3
"""Carries the walk's pictures through a workflow log.

    shots.py pack FOLDER          print every picture as a small JPEG in base64
    shots.py unpack LOG FOLDER    write them back out of a saved log
"""
import base64
import glob
import os
import re
import subprocess
import sys

if sys.argv[1] == "pack":
    for f in sorted(glob.glob(os.path.join(sys.argv[2], "*.png"))):
        jpg = subprocess.run(["convert", f, "-resize", "480x", "-quality", "60", "jpg:-"], capture_output=True).stdout
        b = base64.b64encode(jpg).decode()
        name = os.path.basename(f)[:-4]
        for i in range(0, len(b), 4000):
            print("SHOT", name, b[i:i + 4000])
else:
    out = {}
    for line in open(sys.argv[2], errors="replace"):
        m = re.search(r"SHOT (\S+) (\S+)$", line.rstrip())
        if m:
            out[m[1]] = out.get(m[1], "") + m[2]
    os.makedirs(sys.argv[3], exist_ok=True)
    for name, b in out.items():
        open(os.path.join(sys.argv[3], name + ".jpg"), "wb").write(base64.b64decode(b))
        print(name)
