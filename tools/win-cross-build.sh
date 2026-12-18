#!/usr/bin/env bash
# Installs the Windows cross-compile toolchain on Arch and builds the NSIS installer for the
# native launcher. Run from anywhere: bash tools/win-cross-build.sh
# Output: Launch/target/package/out-windows/ (installer, updater .nsis.zip, LeatherClient-Setup.exe).
set -euo pipefail

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

echo "==> Installing build dependencies (sudo)"
# llvm provides llvm-rc, which embeds the exe icon and version info; 7-Zip packs the updater zip.
sudo pacman -S --needed --noconfirm lld llvm clang nasm base-devel git 7zip

if ! command -v makensis >/dev/null; then
  # nsis pulls in mingw-w64-zlib, which is AUR-only, so an AUR helper is needed to resolve it.
  if ! command -v yay >/dev/null; then
    echo "==> Installing yay-bin from the AUR"
    tmp="$(mktemp -d)"
    git clone https://aur.archlinux.org/yay-bin.git "$tmp/yay-bin"
    (cd "$tmp/yay-bin" && makepkg -si --noconfirm)
    rm -rf "$tmp"
  fi
  echo "==> Installing nsis (and its AUR dependencies) with yay"
  yay -S --needed --noconfirm nsis
fi

rustup target add x86_64-pc-windows-msvc
command -v cargo-xwin >/dev/null || cargo install --locked cargo-xwin

echo "==> Building Windows launcher"
cd "$repo/Launch"
cargo xwin build --release --locked --target x86_64-pc-windows-msvc -p leather-ui

echo "==> Building installer"
packaging/windows/build-installer.sh \
  target/x86_64-pc-windows-msvc/release/leather-ui.exe \
  target/package/out-windows
