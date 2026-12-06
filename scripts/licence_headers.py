#!/usr/bin/env python3
"""Puts the copyright and licence lines at the top of every source file. Standard library only.

  licence_headers.py self-test
  licence_headers.py apply    add the lines to files that lack them
  licence_headers.py check    list files that lack them; exit 1 if there are any

Where ADDITIONAL-TERMS.txt sits at the root, a third line points to it.
"""

import pathlib
import subprocess
import sys

ROOTS = ("app", "core", "provider", "sync", "discover", "build.gradle.kts", "settings.gradle.kts")
COPYRIGHT = "Copyright (C) 2026 OdinHex and the Halko contributors"
LICENCE = "SPDX-License-Identifier: GPL-3.0-or-later"
# A tree that holds this file has terms on top of the licence, and each source file points to them.
TERMS_FILE = "ADDITIONAL-TERMS.txt"
TERMS = f"Additional terms apply under section 7 of the licence: see {TERMS_FILE}"

# Suffix to how a comment line is written: (before, after).
STYLES = {
    ".kt": ("// ", ""), ".kts": ("// ", ""), ".java": ("// ", ""), ".js": ("// ", ""),
    ".css": ("/* ", " */"), ".html": ("<!-- ", " -->"), ".pro": ("# ", ""),
}


def self_test():
    cases = [
        ("A.kt", "package a\n", f"// {COPYRIGHT}\n// {LICENCE}\n\npackage a\n"),
        ("a.css", ":root {}\n", f"/* {COPYRIGHT} */\n/* {LICENCE} */\n\n:root {{}}\n"),
        # The document type stays the first line of a page.
        ("i.html", "<!doctype html>\n<html>\n", f"<!doctype html>\n<!-- {COPYRIGHT} -->\n<!-- {LICENCE} -->\n<html>\n"),
        ("rules.pro", "-keep x\n", f"# {COPYRIGHT}\n# {LICENCE}\n\n-keep x\n"),
        # Already there, and files this doesn't cover, are left alone.
        ("B.kt", f"// {COPYRIGHT}\n// {LICENCE}\n\npackage b\n", f"// {COPYRIGHT}\n// {LICENCE}\n\npackage b\n"),
        ("logo.svg", "<svg/>\n", "<svg/>\n"),
    ]
    failures = [(name, with_header(name, text)) for name, text, want in cases if with_header(name, text) != want]
    # Where the licence has additional terms, every file says so, those that already had the first two lines too.
    top = f"// {COPYRIGHT}\n// {LICENCE}\n// {TERMS}\n"
    with_terms = [
        ("C.kt", "package c\n", top + "\npackage c\n"),
        ("D.kt", f"// {COPYRIGHT}\n// {LICENCE}\n\npackage d\n", top + "\npackage d\n"),
        ("E.kt", top + "\npackage e\n", top + "\npackage e\n"),
        ("b.css", f"/* {COPYRIGHT} */\n/* {LICENCE} */\n\n:root {{}}\n",
         f"/* {COPYRIGHT} */\n/* {LICENCE} */\n/* {TERMS} */\n\n:root {{}}\n"),
        ("j.html", "<!doctype html>\n<html>\n",
         f"<!doctype html>\n<!-- {COPYRIGHT} -->\n<!-- {LICENCE} -->\n<!-- {TERMS} -->\n<html>\n"),
    ]
    failures += [(name, with_header(name, text, True)) for name, text, want in with_terms
                 if with_header(name, text, True) != want]
    for f in failures:
        print("self-test failed:", f)
    return not failures


def with_header(name, text, terms=False):
    style = STYLES.get(pathlib.Path(name).suffix)
    if style is None:
        return text
    before, after = style
    head = "\n".join(text.split("\n", 6)[:6])
    licence, pointer = f"{before}{LICENCE}{after}\n", f"{before}{TERMS}{after}\n"
    if LICENCE in head and (not terms or TERMS in head):
        return text
    if terms and licence in text:
        return text.replace(licence, licence + pointer, 1)
    lines = f"{before}{COPYRIGHT}{after}\n{licence}" + (pointer if terms else "")
    first, newline, rest = text.partition("\n")
    if first.lower().startswith("<!doctype"):
        return first + newline + lines + rest
    return lines + "\n" + text


def sources(repo):
    out = subprocess.run(["git", "-C", str(repo), "ls-files", "-z", "--", *ROOTS], capture_output=True, check=True).stdout
    return [repo / p for p in out.decode().split("\0") if p and pathlib.Path(p).suffix in STYLES]


def run(apply):
    repo = pathlib.Path(__file__).resolve().parent.parent
    lacking = []
    for path in sources(repo):
        text = path.read_text(encoding="utf-8")
        new = with_header(path.name, text, (repo / TERMS_FILE).exists())
        if new != text:
            lacking.append(path.relative_to(repo))
            if apply:
                path.write_text(new, encoding="utf-8")
    if apply:
        print(f"{len(lacking)} file(s) given the lines")
        return True
    for path in lacking:
        print(f"no licence lines: {path}")
    return not lacking


if __name__ == "__main__":
    if sys.argv[1:] == ["self-test"]:
        sys.exit(0 if self_test() else 1)
    if sys.argv[1:] in (["apply"], ["check"]):
        sys.exit(0 if run(sys.argv[1] == "apply") else 1)
    print(__doc__)
    sys.exit(2)
