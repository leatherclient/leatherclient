#!/usr/bin/env bash
# Builds "Leather Client.app" and a DMG from an already-built launcher binary. Runs on macOS.
#
#   packaging/macos/build-app.sh <path/to/leather-ui> <out-dir> <label>
#
# Writes LeatherClient-macOS-<label>.app.zip and LeatherClient-macOS-<label>.dmg. The app is
# ad-hoc signed (enough for Apple Silicon to run it); Developer ID signing and notarisation happen
# outside CI, as before. Self-update is not supported on macOS, so there is no updater archive.
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/../common.sh"

bin=${1:?usage: build-app.sh <leather-ui binary> <out-dir> <label>}
out=${2:?usage: build-app.sh <leather-ui binary> <out-dir> <label>}
label=${3:?usage: build-app.sh <leather-ui binary> <out-dir> <label>}
version=$(launcher_version)
work="$LAUNCH/target/package/macos-$label"
app="$work/Leather Client.app"

rm -rf "$work" && mkdir -p "$app/Contents/MacOS" "$app/Contents/Resources" "$out"
out=$(cd "$out" && pwd)
install -m755 "$bin" "$app/Contents/MacOS/leather-client"
cp "$LAUNCH/packaging/macos/icon.icns" "$app/Contents/Resources/icon.icns"
# resource_dir() looks in Contents/Resources for assets/.
stage_resources "$app/Contents/Resources"

cat > "$app/Contents/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleDevelopmentRegion</key><string>en</string>
  <key>CFBundleDisplayName</key><string>Leather Client</string>
  <key>CFBundleExecutable</key><string>leather-client</string>
  <key>CFBundleIconFile</key><string>icon.icns</string>
  <key>CFBundleIdentifier</key><string>com.leatherclient.app</string>
  <key>CFBundleInfoDictionaryVersion</key><string>6.0</string>
  <key>CFBundleName</key><string>Leather Client</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleShortVersionString</key><string>$version</string>
  <key>CFBundleVersion</key><string>$version</string>
  <key>LSApplicationCategoryType</key><string>public.app-category.games</string>
  <key>LSMinimumSystemVersion</key><string>11.0</string>
  <key>NSHighResolutionCapable</key><true/>
  <key>NSHumanReadableCopyright</key><string>Copyright 2026 Leather Client. All rights reserved.</string>
</dict>
</plist>
PLIST

codesign --force --deep --sign - "$app"

ditto -c -k --sequesterRsrc --keepParent "$app" "$out/LeatherClient-macOS-$label.app.zip"
dmgroot="$work/dmg"
mkdir -p "$dmgroot"
cp -R "$app" "$dmgroot/"
ln -s /Applications "$dmgroot/Applications"
hdiutil create -quiet -volname "Leather Client" -srcfolder "$dmgroot" -ov -format UDZO "$out/LeatherClient-macOS-$label.dmg"

echo "macOS app v$version ($label):"
ls -la "$out"
