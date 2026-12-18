#!/usr/bin/env bash
# Builds the Windows NSIS installer and the updater archive from an already-built launcher exe.
#
#   packaging/windows/build-installer.sh <path/to/leather-ui.exe> <out-dir>
#
# Writes to <out-dir>:
#   Leather.Client_<v>_x64-setup.exe          the installer
#   Leather.Client_<v>_x64-setup.nsis.zip     what the updater downloads (installer inside)
#   LeatherClient-Setup.exe (+ .sha256)       the stable name the site and bootstrap stub fetch
# Signing the .nsis.zip is a separate step (packaging/sign-update.sh).
#
# Needs makensis (NSIS 3) and zip/7z; works on Linux (cross build) and in Git Bash on Windows.
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/../common.sh"

exe=${1:?usage: build-installer.sh <leather-ui.exe> <out-dir>}
out=${2:?usage: build-installer.sh <leather-ui.exe> <out-dir>}
version=$(launcher_version)
work="$LAUNCH/target/package/windows"
stage="$work/stage"

rm -rf "$stage" && mkdir -p "$stage" "$out"
out=$(cd "$out" && pwd)
cp "$exe" "$stage/Leather Client.exe"
cp "$LAUNCH/assets/icon.ico" "$stage/icon.ico"
stage_resources "$stage"

# NSIS takes Windows-style paths when it runs natively; makensis on Linux is happy with /.
native() { if command -v cygpath >/dev/null; then cygpath -w "$1"; else printf '%s' "$1"; fi; }
size_kb=$(du -sk "$stage" | cut -f1)
setup="Leather.Client_${version}_x64-setup.exe"

makensis -V2 -INPUTCHARSET UTF8 \
  -DVERSION="$version" \
  -DSRCDIR="$(native "$stage")" \
  -DOUTFILE="$(native "$out/$setup")" \
  -DESTIMATEDSIZE="$size_kb" \
  "$(native "$LAUNCH/packaging/windows/installer.nsi")"

rm -f "$out/$setup.nsis.zip"
(cd "$out" && if command -v zip >/dev/null; then zip -q -9 "${setup%.exe}.nsis.zip" "$setup"; else 7z a -tzip -mx=9 "${setup%.exe}.nsis.zip" "$setup" >/dev/null; fi)
cp "$out/$setup" "$out/LeatherClient-Setup.exe"
(cd "$out" && sha256sum LeatherClient-Setup.exe | sed 's/\*//' > LeatherClient-Setup.exe.sha256)

echo "Windows installer v$version:"
ls -la "$out"
