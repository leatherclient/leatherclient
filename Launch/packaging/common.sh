# Shared by the packaging scripts. Source it; it sets $LAUNCH (the Launch/ dir) and $REPO.
LAUNCH="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO="$(cd "$LAUNCH/.." && pwd)"

# The release version: `workspace.package.version` in Launch/Cargo.toml is the only place it is set.
launcher_version() {
  # awk, not sed: macOS's BSD sed rejects the GNU-style one-liner this used to be.
  awk -F'"' '/^\[workspace\.package\]/ { f = 1; next } /^\[/ { f = 0 } f && /^version *=/ { print $2; exit }' "$LAUNCH/Cargo.toml"
}

# Copies the files the launcher reads from next to its executable (`resource_dir()`) into $1:
# the companion and bridge jars it installs into instances, versions.json, and the instance
# background art. Same jar set the Tauri bundle shipped.
stage_resources() {
  local dest=$1 f
  mkdir -p "$dest/assets/mods" "$dest/assets/backround"
  cp "$REPO/LICENSE.txt" "$dest/LICENSE.txt"
  cp "$REPO/THIRD_PARTY_NOTICES.md" "$dest/THIRD_PARTY_NOTICES.md"
  for f in \
    1.8.9/LeatherCompanion.jar \
    1.21.1/LeatherCompanion.jar \
    26.2/LeatherCompanion.jar \
    bridge/LeatherBridge-1.8.9.jar \
    bridge/LeatherBridge.jar \
    bridge/LeatherBridge-26.2.jar \
    versions.json
  do
    mkdir -p "$dest/assets/mods/$(dirname "$f")"
    cp "$REPO/assets/mods/$f" "$dest/assets/mods/$f"
  done
  cp "$REPO"/assets/backround/*.png "$dest/assets/backround/"
}
