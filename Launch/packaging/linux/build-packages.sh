#!/usr/bin/env bash
# Builds every Linux package from an already-built launcher binary.
#
#   packaging/linux/build-packages.sh <path/to/leather-ui> <out-dir>
#
# Writes to <out-dir> (the names every earlier release used):
#   leather-client_<v>_amd64.AppImage            portable build; updates itself
#   leather-client_<v>_amd64.AppImage.tar.gz     what the AppImage updater downloads
#   leather-client_<v>_amd64.deb
#   leather-client_<v>_x86_64.rpm                (skipped with a warning when rpmbuild is missing)
#   leather-client-flatpak-<v>-x86_64.tar.gz     the prebuilt tarball the Flathub manifest unpacks
#   flathub/                                     desktop file + metainfo the manifest fetches
# Signing and checksums are separate steps (packaging/sign-update.sh, CI).
# SKIP_APPIMAGE=1 skips the AppImage (it downloads appimagetool unless one is on PATH).
#
# deb, rpm and Flatpak use the layout the Tauri packages had, so they upgrade over them and the
# Flathub manifest needs no change: /usr/bin/leather-client + "/usr/lib/Leather Client/" resources.
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/../common.sh"

bin=${1:?usage: build-packages.sh <leather-ui binary> <out-dir>}
out=${2:?usage: build-packages.sh <leather-ui binary> <out-dir>}
version=$(launcher_version)
work="$LAUNCH/target/package/linux"
meta="$LAUNCH/packaging/linux"
icon="$meta/icon-512.png"   # 512x512, what Flathub asks for
id=net.leatherclient.LeatherClient

rm -rf "$work" && mkdir -p "$work" "$out"
out=$(cd "$out" && pwd)
mkdir -p "$work/resources"
stage_resources "$work/resources"

# The window's app id is "leather-client" (Flatpak: its app id), so non-Flatpak desktop files carry a
# matching StartupWMClass for docks to pair the window with the launcher icon.
desktop_with_wmclass() { # desktop_with_wmclass <icon-name> <dest>
  sed -e "s/^Icon=.*/Icon=$1/" "$meta/$id.desktop" > "$2"
  grep -q '^StartupWMClass=' "$2" || echo 'StartupWMClass=leather-client' >> "$2"
}

root="$work/root"
install -Dm755 "$bin" "$root/usr/bin/leather-client"
mkdir -p "$root/usr/lib/Leather Client"
cp -a "$work/resources/." "$root/usr/lib/Leather Client/"
install -Dm644 "$icon" "$root/usr/share/icons/hicolor/512x512/apps/$id.png"
mkdir -p "$root/usr/share/applications" "$root/usr/share/metainfo"
desktop_with_wmclass "$id" "$root/usr/share/applications/$id.desktop"
install -Dm644 "$meta/$id.metainfo.xml" "$root/usr/share/metainfo/$id.metainfo.xml"
installed_kb=$(du -sk "$root" | cut -f1)

# deb, assembled directly (ar + tar) so it builds on any distro, not only where dpkg-deb exists.
deb="$work/deb"
mkdir -p "$deb/control"
cat > "$deb/control/control" <<CONTROL
Package: leather-client
Version: $version
Architecture: amd64
Maintainer: Leather Client <hi@leatherclient.net>
Installed-Size: $installed_kb
Depends: libc6 (>= 2.35), libgcc-s1, libxkbcommon0, libxkbcommon-x11-0, libwayland-client0 | libx11-6, xdg-desktop-portal
Section: games
Priority: optional
Homepage: https://leatherclient.net
Description: A performance-focused Minecraft launcher and client
 Leather Client is a Minecraft launcher for managing instances, Java runtimes,
 Microsoft sign-in, performance mods, and client updates.
CONTROL
(cd "$root" && find . -type f -printf '%P\0' | sort -z | xargs -0 md5sum) > "$deb/control/md5sums"
echo "2.0" > "$deb/debian-binary"
tar --owner=0 --group=0 --numeric-owner -C "$deb/control" -cJf "$deb/control.tar.xz" .
tar --owner=0 --group=0 --numeric-owner -C "$root" -cJf "$deb/data.tar.xz" .
debfile="$out/leather-client_${version}_amd64.deb"
rm -f "$debfile"
(cd "$deb" && ar rcD "$debfile" debian-binary control.tar.xz data.tar.xz)

# rpm
if command -v rpmbuild >/dev/null; then
  rpmtop="$work/rpm"
  mkdir -p "$rpmtop"/{BUILD,RPMS,SOURCES,SPECS,SRPMS}
  cat > "$rpmtop/SPECS/leather-client.spec" <<SPEC
%define debug_package %{nil}
%define __strip /bin/true
%define _build_id_links none
Name: leather-client
Version: $version
Release: 1
Summary: A performance-focused Minecraft launcher and client
License: LicenseRef-proprietary
URL: https://leatherclient.net
BuildArch: x86_64

%description
Leather Client is a Minecraft launcher for managing instances, Java runtimes,
Microsoft sign-in, performance mods, and client updates.

%install
cp -a "$root/." %{buildroot}/

%files
/usr/bin/leather-client
"/usr/lib/Leather Client"
/usr/share/applications/$id.desktop
/usr/share/icons/hicolor/512x512/apps/$id.png
/usr/share/metainfo/$id.metainfo.xml
SPEC
  rpmbuild --quiet --define "_topdir $rpmtop" -bb "$rpmtop/SPECS/leather-client.spec"
  cp "$(find "$rpmtop/RPMS" -name '*.rpm' | head -1)" "$out/leather-client_${version}_x86_64.rpm"
else
  echo "warning: rpmbuild not found, skipping the .rpm" >&2
fi

if [ "${SKIP_APPIMAGE:-}" = 1 ]; then
  echo "SKIP_APPIMAGE=1: not building the AppImage" >&2
else
  # The binary sits at the AppDir root with its assets beside it, so resource_dir() finds them next to
  # the executable; AppRun is a symlink to it.
  appdir="$work/LeatherClient.AppDir"
  mkdir -p "$appdir"
  install -m755 "$bin" "$appdir/leather-client"
  cp -a "$work/resources/." "$appdir/"
  ln -s leather-client "$appdir/AppRun"
  cp "$icon" "$appdir/leather-client.png"
  ln -s leather-client.png "$appdir/.DirIcon"
  desktop_with_wmclass leather-client "$appdir/leather-client.desktop"

  tool=$(command -v appimagetool || echo "$LAUNCH/target/package/appimagetool-x86_64.AppImage")
  if [ ! -x "$tool" ]; then
    curl -fsSL -o "$tool" https://github.com/AppImage/appimagetool/releases/download/1.9.0/appimagetool-x86_64.AppImage
    chmod +x "$tool"
  fi
  appimage="leather-client_${version}_amd64.AppImage"
  # Extract-and-run: CI runners (and containers) have no FUSE to mount the tool itself.
  APPIMAGE_EXTRACT_AND_RUN=1 ARCH=x86_64 "$tool" --no-appstream "$appdir" "$out/$appimage" >/dev/null
  tar -C "$out" -czf "$out/$appimage.tar.gz" "$appimage"
fi

# leather-client, icon.png, resources/ -> "/app/lib/Leather Client", libs/ -> /app/lib. The native
# launcher needs no extra libraries from outside the GNOME runtime, so libs/ is empty.
fp="$work/flatpak"
mkdir -p "$fp/resources/linux" "$fp/libs"
install -m755 "$bin" "$fp/leather-client"
cp "$icon" "$fp/icon.png"
cp -a "$work/resources/." "$fp/resources/"
cp "$meta/$id.desktop" "$meta/$id.metainfo.xml" "$fp/resources/linux/"
tar -C "$fp" -czf "$out/leather-client-flatpak-${version}-x86_64.tar.gz" .

mkdir -p "$out/flathub"
cp "$meta/$id.desktop" "$meta/$id.metainfo.xml" "$out/flathub/"

echo "Linux packages v$version:"
ls -la "$out" "$out/flathub"
