#!/usr/bin/env python3
# SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
"""Reduces `cargo about generate --format json` to what the app's licences screen shows:
each crate's name, version and licence entries, and each entry's name and text. Drops paths
and author lists, so nothing about the build machine ends up in the app.

usage: rust-licences.py <cargo-about.json> <out.json>
"""
import json
import sys

about = json.load(open(sys.argv[1]))
licences, crates = {}, {}
for i, lic in enumerate(about["licenses"]):
    key = f"{lic['id']}#{i}"
    licences[key] = {"name": lic["name"], "content": lic["text"].strip()}
    for use in lic["used_by"]:
        c = use["crate"]
        crates.setdefault((c["name"], c["version"]), []).append(key)
out = {
    # The same shape as AboutLibraries' aboutlibraries.json, so the app parses both alike.
    "libraries": [
        {"uniqueId": n, "name": n, "artifactVersion": v, "licenses": ids} for (n, v), ids in sorted(crates.items())
    ],
    "licenses": licences,
}
json.dump(out, open(sys.argv[2], "w"), separators=(",", ":"))
print(f"rust licences: {len(crates)} crates, {len(licences)} licence texts")
