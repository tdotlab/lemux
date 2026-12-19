#!/data/data/com.lmxlab/files/usr/bin/python3
"""Retarget Termux packages and binaries from com.termux to com.lmxlab.

Same idea as Tenrex's retarget.py (com.termux -> com.cdxlab): the two names have the
same length, so the swap moves no offset inside an ELF file or a compiled string. Only
path-like uses are replaced: "com.termux" followed by a dot, colon, letter, digit or
underscore (com.termux.api, com.termux:termux-am-library) names another app or a
library and is left alone.

Unlike Tenrex's version this one streams. The Hermes .deb unpacks to ~900 MB, which
would not fit in a phone's memory twice over; here only one file of the package is
held at a time (the largest is ~50 MB) and the rewritten archive goes to a temporary
file beside the original.

    retarget.py FILE...          rewrite plain files in place
    retarget.py --deb DEB...     rewrite .deb archives in place (member names, link
                                 targets, contents, maintainer scripts)
    retarget.py --apt-hook       read .deb paths from stdin (apt's Pre-Install-Pkgs format)
    retarget.py --tree DIR       rewrite an unpacked tree in place: file contents, symlink
                                 targets, and file or directory names (for a whole prefix)
"""
import gzip
import hashlib
import os
import re
import shutil
import sys
import tarfile
import tempfile

OLD = b"com.termux"
NEW = b"com.lmxlab"
assert len(OLD) == len(NEW)
PATTERN = re.compile(rb"com\.termux(?![.:A-Za-z0-9_])")
CHUNK = 1 << 20


def retarget_bytes(data):
    if OLD not in data:
        return data, 0
    return PATTERN.subn(NEW, data)


def retarget_str(s):
    if not s or "com.termux" not in s:
        return s
    return retarget_bytes(s.encode("utf-8", "surrogateescape"))[0].decode("utf-8", "surrogateescape")


def retarget_file(path):
    with open(path, "rb") as f:
        data = f.read()
    out, n = retarget_bytes(data)
    if n:
        tmp = path + ".retarget"
        with open(tmp, "wb") as f:
            f.write(out)
        os.chmod(tmp, os.stat(path).st_mode)
        os.replace(tmp, path)
    return n


class Slice:
    """Read-only view of one ar member, so tarfile can stream it without loading it."""

    def __init__(self, f, offset, size):
        self.f, self.pos, self.end = f, offset, offset + size

    def read(self, n=-1):
        left = self.end - self.pos
        n = left if n is None or n < 0 else min(n, left)
        self.f.seek(self.pos)
        data = self.f.read(n)
        self.pos += len(data)
        return data


def ar_members(f):
    """(name, offset, size) for each member of an ar archive."""
    if f.read(8) != b"!<arch>\n":
        raise ValueError("not a .deb (no ar header)")
    out = []
    while True:
        head = f.read(60)
        if len(head) < 60:
            return out
        name = head[:16].decode().strip().rstrip("/")
        size = int(head[48:58].decode().strip())
        out.append((name, f.tell(), size))
        f.seek(size + (size % 2), os.SEEK_CUR)


def retarget_tar(src_fileobj, dst_path, md5=None, sums=None):
    """Stream a (compressed) tar into a gzip'd tar at dst_path. Returns the replacement count.
    With md5 (a dict), records each regular file's MD5. With sums, rewrites an md5sums
    member's lines for the files listed there."""
    count = 0
    try:
        src = tarfile.open(fileobj=src_fileobj, mode="r|*")
    except tarfile.ReadError as e:
        raise ValueError("cannot read tar member (compression this Python lacks?): %s" % e)
    with open(dst_path, "wb") as raw, gzip.GzipFile(fileobj=raw, mode="wb", compresslevel=1, mtime=0) as gz:
        dst = tarfile.open(fileobj=gz, mode="w|", format=tarfile.GNU_FORMAT)
        for m in src:
            name, link = retarget_str(m.name), retarget_str(m.linkname)
            count += (name != m.name) + (link != m.linkname)
            m.name, m.linkname = name, link
            if not m.isfile():
                dst.addfile(m)
                continue
            data, n = retarget_bytes(src.extractfile(m).read())
            count += n
            if md5 is not None:
                md5[name.lstrip("./")] = hashlib.md5(data).hexdigest()
            if sums and name.lstrip("./") == "md5sums":
                lines = []
                for line in data.decode("utf-8", "surrogateescape").splitlines():
                    digest, _, p = line.partition("  ")
                    lines.append("%s  %s" % (sums.get(p, digest), p))
                data = ("\n".join(lines) + "\n").encode("utf-8", "surrogateescape")
            m.size = len(data)
            dst.addfile(m, _Bytes(data))
        dst.close()
    return count


class _Bytes:
    def __init__(self, data):
        self.data, self.pos = data, 0

    def read(self, n=-1):
        end = len(self.data) if n is None or n < 0 else self.pos + n
        out = self.data[self.pos:end]
        self.pos += len(out)
        return out


def ar_header(name, size):
    return ("%-16s%-12s%-6s%-6s%-8s%-10s`\n" % (name, "0", "0", "0", "100644", size)).encode()


def retarget_deb(path):
    work = tempfile.mkdtemp(prefix=".retarget-", dir=os.path.dirname(os.path.abspath(path)))
    try:
        with open(path, "rb") as f:
            members = ar_members(f)
            md5, out, total = {}, {}, 0
            # data first, so control's md5sums can follow the rewritten files
            order = sorted(members, key=lambda m: not m[0].startswith("data.tar"))
            for name, off, size in order:
                if not name.startswith(("control.tar", "data.tar")):
                    continue
                is_data = name.startswith("data.tar")
                new = name.split(".tar")[0] + ".tar.gz"
                dst = os.path.join(work, new)
                total += retarget_tar(Slice(f, off, size), dst,
                                      md5=md5 if is_data else None, sums=None if is_data else md5)
                out[name] = (new, dst)
            if not total:
                return 0
            tmp = path + ".retarget"
            with open(tmp, "wb") as w:
                w.write(b"!<arch>\n")
                for name, off, size in members:  # original order: debian-binary, control, data
                    if name in out:
                        new, dst = out[name]
                        size = os.path.getsize(dst)
                        w.write(ar_header(new, size))
                        with open(dst, "rb") as r:
                            shutil.copyfileobj(r, w, CHUNK)
                    else:
                        w.write(ar_header(name, size))
                        f.seek(off)
                        shutil.copyfileobj(Slice(f, off, size), w, CHUNK)
                    if size % 2:
                        w.write(b"\n")
        os.replace(tmp, path)
        return total
    finally:
        shutil.rmtree(work, ignore_errors=True)


def retarget_tree(root):
    """Contents, symlink targets and names under root. Names are renamed bottom-up so a
    walk never loses its place. Compressed files (zip, gz, xz) are not looked into."""
    total = 0
    for d, dirs, names in os.walk(root, topdown=False):
        for n in names + dirs:
            p = os.path.join(d, n)
            if os.path.islink(p):
                t = os.readlink(p)
                nt = retarget_str(t)
                if nt != t:
                    os.unlink(p)
                    os.symlink(nt, p)
                    total += 1
            elif os.path.isfile(p):
                total += retarget_file(p)
            nn = retarget_str(n)
            if nn != n:
                os.rename(p, os.path.join(d, nn))
                total += 1
    return total


def main(argv):
    if argv[:1] == ["--tree"]:
        for root in argv[1:]:
            print("retarget: %s (%d)" % (root, retarget_tree(root)), file=sys.stderr)
        return 0
    if argv[:1] == ["--apt-hook"]:
        paths, mode = [l.strip() for l in sys.stdin if l.strip().endswith(".deb")], "deb"
    elif argv[:1] == ["--deb"]:
        paths, mode = argv[1:], "deb"
    else:
        paths, mode = argv, "file"
    for p in paths:
        n = retarget_deb(p) if mode == "deb" else retarget_file(p)
        if n:
            print("retarget: %s (%d)" % (os.path.basename(p), n), file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
