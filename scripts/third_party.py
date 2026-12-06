#!/usr/bin/env python3
"""The third-party notices and native-library source that every release carries. Standard library only.

  third_party.py self-test
  third_party.py check             the pinned list still matches the build and the notices
  third_party.py bundle <folder>   fetch the pinned sources, verify them and write the release files

scripts/third_party.json pins each native library by version, address and checksum. The versions inside NextLib come
from its own build script (ffmpeg/setup.sh): when NextLib changes, read that script again and update the list.
"""

import gzip
import hashlib
import io
import json
import pathlib
import re
import shutil
import sys
import tarfile
import urllib.request

REPO = pathlib.Path(__file__).resolve().parent.parent
BUNDLE = "third-party-source.tar.gz"
NOTICES = "THIRD-PARTY-NOTICES.txt"


def self_test():
    item = {"name": "NextLib", "version": "1.2", "licence": "GPL-3.0", "file": "nextlib-1.2.tar.gz",
            "url": "https://example.com/n.tar.gz", "sha256": hashlib.sha256(b"source").hexdigest()}
    toml = '[versions]\nnextlib = "1.2"\n'
    notices = "- NextLib (audio decoders) 1.2: GPL-3.0\n"
    bad = []

    def expect(what, ok):
        if not ok:
            bad.append(what)

    expect("a matching list passes", problems([item], toml, notices) == [])
    expect("a NextLib update is caught", problems([item], toml.replace("1.2", "1.3"), notices) != [])
    expect("a library missing from the notices is caught", problems([item], toml, "nothing\n") != [])
    expect("another version in the notices is caught", problems([item], toml, notices.replace("1.2:", "1.25:")) != [])
    expect("the right bytes pass", matches(item, b"source"))
    expect("other bytes fail", not matches(item, b"tampered"))
    text = readme([item])
    expect("the readme names the file, address and checksum", all(item[k] in text for k in ("file", "url", "sha256")))
    first, second = archive({"b": b"2", "a": b"1"}), archive({"a": b"1", "b": b"2"})
    expect("the same files make the same archive", first == second)
    with tarfile.open(fileobj=io.BytesIO(first), mode="r:gz") as tar:
        expect("files sit in one folder", tar.getnames() == ["third-party-source/a", "third-party-source/b"])
    for what in bad:
        print("self-test failed:", what)
    return not bad


def problems(items, toml, notices):
    found = []
    built = re.search(r'^nextlib\s*=\s*"([^"]+)"', toml, re.MULTILINE)
    pinned = next(i["version"] for i in items if i["name"] == "NextLib")
    if built is None or built.group(1) != pinned:
        found.append(f"NextLib is {built.group(1) if built else 'missing'} in the build but {pinned} in third_party.json")
    for i in items:
        line = rf"^- {re.escape(i['name'])}(?: \([^)]*\))? {re.escape(i['version'])}:"
        if not re.search(line, notices, re.MULTILINE):
            found.append(f"{NOTICES} doesn't list {i['name']} {i['version']}")
    return found


def matches(item, data):
    return hashlib.sha256(data).hexdigest() == item["sha256"]


def readme(items):
    head = ("Source of the third-party native libraries in this release.\n\n"
            "NextLib's build script, ffmpeg/setup.sh inside its archive, holds the exact versions and\n"
            "build options used for the libraries below.\n\n")
    return head + "".join(
        f"{i['file']}\n  {i['name']} {i['version']}, {i['licence']}\n  from {i['url']}\n  sha256 {i['sha256']}\n"
        for i in items)


def archive(files):
    """A tar.gz of [files] in one folder, the same bytes for the same files."""
    raw = io.BytesIO()
    with tarfile.open(fileobj=raw, mode="w", format=tarfile.USTAR_FORMAT) as tar:
        for name in sorted(files):
            info = tarfile.TarInfo(f"third-party-source/{name}")
            info.size = len(files[name])
            info.mode = 0o644
            tar.addfile(info, io.BytesIO(files[name]))
    # The sources are compressed already: level 1 keeps this quick, and a fixed time keeps it repeatable.
    return gzip.compress(raw.getvalue(), compresslevel=1, mtime=0)


def manifest():
    return json.loads((REPO / "scripts/third_party.json").read_text())["components"]


def check():
    found = problems(manifest(), (REPO / "gradle/libs.versions.toml").read_text(), (REPO / NOTICES).read_text())
    for line in found:
        print(line)
    return not found


def bundle(out):
    if not check():
        return False
    out.mkdir(parents=True, exist_ok=True)
    files = {}
    for item in manifest():
        request = urllib.request.Request(item["url"], headers={"User-Agent": "source-bundle"})
        with urllib.request.urlopen(request, timeout=300) as response:
            data = response.read()
        if not matches(item, data):
            print(f"{item['file']}: the download doesn't match the pinned checksum")
            return False
        files[item["file"]] = data
        print(f"{item['file']}: {len(data)} bytes, checksum matches")
    files["README.txt"] = readme(manifest()).encode()
    (out / BUNDLE).write_bytes(archive(files))
    shutil.copyfile(REPO / NOTICES, out / NOTICES)
    for name in (BUNDLE, NOTICES):
        digest = hashlib.sha256((out / name).read_bytes()).hexdigest()
        (out / f"{name}.sha256").write_text(f"{digest}  {name}\n")
    return True


if __name__ == "__main__":
    args = sys.argv[1:]
    if args == ["self-test"]:
        sys.exit(0 if self_test() else 1)
    if args == ["check"]:
        sys.exit(0 if check() else 1)
    if len(args) == 2 and args[0] == "bundle":
        sys.exit(0 if bundle(pathlib.Path(args[1])) else 1)
    print(__doc__)
    sys.exit(2)
