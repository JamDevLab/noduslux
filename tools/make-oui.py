#!/usr/bin/env python3
"""Convert an IEEE OUI list to app/src/main/assets/oui.txt ("AABBCC<TAB>Vendor", sorted).

Input is either the old tab-separated format ("AA:BB:CC<TAB>Vendor", first line is a date)
the current IEEE oui.txt (https://standards-oui.ieee.org/oui/oui.txt), or oui.csv (Registry,Assignment,Organization Name,Organization Address).
Usage: tools/make-oui.py INPUT [OUTPUT]
"""
import csv
import re
import sys


def read(path):
    with open(path, encoding="utf-8", errors="replace", newline="") as f:
        head = f.readline()
        f.seek(0)
        if head.startswith("OUI/MA-L"):
            # IEEE oui.txt: "AA-BB-CC   (hex)<TAB><TAB>Vendor"
            rows = (re.match(r"([0-9A-Fa-f]{2})-([0-9A-Fa-f]{2})-([0-9A-Fa-f]{2})\s+\(hex\)\s+(.*)", line) for line in f)
            rows = (("".join(m.group(1, 2, 3)), m.group(4)) for m in rows if m)
        elif head.startswith("Registry,"):
            # Only MA-L (24-bit) assignments; MA-M/MA-S have longer prefixes.
            rows = ((r["Assignment"], r["Organization Name"]) for r in csv.DictReader(f) if r["Registry"] == "MA-L")
        else:
            rows = (line.rstrip("\n").split("\t", 1) for line in f if "\t" in line)
            rows = ((a.replace(":", ""), v) for a, v in rows)
        out = {}
        for prefix, vendor in rows:
            prefix = prefix.strip().upper()
            vendor = re.sub(r"\s+", " ", vendor).strip()
            if re.fullmatch(r"[0-9A-F]{6}", prefix) and vendor:
                out[prefix] = vendor
        return out


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    out_path = sys.argv[2] if len(sys.argv) > 2 else "app/src/main/assets/oui.txt"
    entries = read(sys.argv[1])
    with open(out_path, "w", encoding="utf-8", newline="\n") as f:
        for prefix in sorted(entries):
            f.write(f"{prefix}\t{entries[prefix]}\n")
    print(f"{len(entries)} entries -> {out_path}")


if __name__ == "__main__":
    main()
