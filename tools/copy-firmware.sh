#!/usr/bin/env bash
# Copies the built firmware (firmware/build, after `idf.py build`) into the app, with the
# manifest assets/firmware/flash.json that the app's USB flasher reads (version, offsets, files).
set -euo pipefail
cd "$(dirname "$0")/.."
build=firmware/build
dest=app/src/main/assets/firmware
[ -f "$build/flasher_args.json" ] || { echo "No firmware build: run idf.py build in firmware/ first." >&2; exit 1; }
rm -rf "$dest" && mkdir -p "$dest"
python3 - "$build" "$dest" <<'PY'
import json, shutil, sys, os
build, dest = sys.argv[1], sys.argv[2]
args = json.load(open(os.path.join(build, "flasher_args.json")))
version = json.load(open(os.path.join(build, "project_description.json")))["project_version"]
files = []
for offset, path in sorted(args["flash_files"].items(), key=lambda kv: int(kv[0], 16)):
    name = os.path.basename(path)
    shutil.copy(os.path.join(build, path), os.path.join(dest, name))
    files.append({"offset": offset, "file": name})
json.dump({"version": version, "files": files}, open(os.path.join(dest, "flash.json"), "w"), indent=1)
print(f"Firmware {version}: " + ", ".join(f"{f['file']} @ {f['offset']}" for f in files))
PY
