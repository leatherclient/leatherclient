#!/usr/bin/env bash
# Signs updater archives with the launcher's minisign key, writing <file>.sig next to each.
# The signature format is the one every installed launcher (Tauri or native) verifies.
#
#   TAURI_SIGNING_PRIVATE_KEY=... TAURI_SIGNING_PRIVATE_KEY_PASSWORD=... packaging/sign-update.sh <file>...
set -euo pipefail
: "${TAURI_SIGNING_PRIVATE_KEY:?set TAURI_SIGNING_PRIVATE_KEY (the updater private key)}"
for f in "$@"; do
  npx --yes @tauri-apps/cli@2.12.4 signer sign \
    --private-key "$TAURI_SIGNING_PRIVATE_KEY" \
    --password "${TAURI_SIGNING_PRIVATE_KEY_PASSWORD:-}" \
    "$f"
  [ -s "$f.sig" ] || { echo "signing produced no $f.sig" >&2; exit 1; }
done
