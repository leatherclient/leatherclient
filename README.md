# Leather Client

A free, native Rust Minecraft launcher with a built-in Fabric companion mod for Windows, macOS, and Linux.

- Official downloads & site: https://leatherclient.net
- License: **DogeGage Source Available License v1.0** ([LICENSE.txt](LICENSE.txt))
- Contributing: [CONTRIBUTING.md](CONTRIBUTING.md)

## Features

- Native Rust + `iced` launcher (no Electron or WebView overhead)
- Supports Minecraft **1.8.9**, **1.21 to 1.21.11**, and **26.1 to 26.4**
- Instance management, Modrinth mod/resource pack/shader/modpack browsing, and automatic Java runtime setup
- Microsoft account authentication
- In-game Fabric companion mod with Right-Shift HUD/PvP menu, cosmetics (Back Papers & badges), friends/presence, and screenshots gallery
- Dual-key Ed25519 cryptographically signed mod & bridge updates + LeatherTrust security advisories

## Repository layout

- `Launch/` - Native Rust launcher (`Launch/src/` UI, `Launch/leather-core/` core logic, `Launch/bootstrap/` Windows stub, `Launch/packaging/` installers)
- `companion/` - Per-version Fabric companion mod and bridge shims (`1.21.1` universal 1.21-1.21.11 source, `26.1` to `26.4` ports, and archived `1.8.9`; see [COMPANION.md](companion/1.21.1/LeatherCompanion/COMPANION.md))
- `LeatherAuthBridge/` - Paper/Spigot server plugin for Leather Network authentication
- `assets/` - Launcher assets and dual-signed companion/bridge jars + `versions.json`
- `tools/` - Dev and release scripts (`sign_mods.py`, `win-cross-build.sh`, `ui-diff/`)

## Building from source

### Launcher (Rust)

Requires the Rust stable toolchain (`rustup`):

```bash
cd Launch
cargo test --locked
cargo run -p leather-ui
```

### Companion mod (Java)

Requires **JDK 21** and **Gradle 8.8** for 1.21.x (or **JDK 25** for 26.x):

```bash
cd companion/1.21.1/LeatherCompanion
gradle build   # Windows: gradlew.bat build
```

Note: 1.8.9 companion builds from source are currently broken; see [COMPANION.md](companion/1.21.1/LeatherCompanion/COMPANION.md) for details.

## License summary

Leather Client is **source-available**, not open source. Under the [DogeGage Source Available License v1.0](LICENSE.txt):

- You **may** read the code, learn from it, build and modify it for your own private local use, fork it on GitHub, and open pull requests.
- You **may not** redistribute compiled binaries, rebrand or resell it, publish standalone re-uploads, or bypass Protected Mechanisms (authentication, entitlements, updater/signing checks, or dev/beta gates).

See [LICENSE.txt](LICENSE.txt) for the full terms. Third-party components and their license texts are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Security

Please do not open public GitHub issues for security vulnerabilities. Report them directly to **hi@leatherclient.net**.

## Contributors

Feel free to add your name to [iwashere.txt](iwashere.txt) when you open a PR.

---

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.
