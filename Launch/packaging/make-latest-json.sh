#!/usr/bin/env bash
# Writes the update manifest every installed launcher polls (Tauri 1.1.x builds and native ones):
#   https://github.com/Leather-Client/version/releases/latest/download/latest.json
#
#   packaging/make-latest-json.sh <out.json> <notes> <windows .nsis.zip.sig> <linux .AppImage.tar.gz.sig>
#
# URLs point at the v<version> release on Leather-Client/version, with the file names CI produces.
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"

out=${1:?usage: make-latest-json.sh <out.json> <notes> <win sig> <linux sig>}
notes=${2:?notes}
win_sig=${3:?windows signature file}
linux_sig=${4:?linux signature file}
version=$(launcher_version)
base="https://github.com/Leather-Client/version/releases/download/v$version"

python3 - "$out" "$version" "$notes" "$base" "$win_sig" "$linux_sig" <<'PY'
import json, sys, datetime
out, version, notes, base, win_sig, linux_sig = sys.argv[1:]
read = lambda p: open(p).read().strip()
manifest = {
    "version": f"v{version}",
    "notes": notes,
    "pub_date": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z"),
    "platforms": {
        "windows-x86_64": {
            "signature": read(win_sig),
            "url": f"{base}/Leather.Client_{version}_x64-setup.nsis.zip",
        },
        "linux-x86_64": {
            "signature": read(linux_sig),
            "url": f"{base}/leather-client_{version}_amd64.AppImage.tar.gz",
        },
    },
}
json.dump(manifest, open(out, "w"), indent=2)
print(open(out).read())
PY
