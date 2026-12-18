# Contributing to Leather Client

Pull requests, bug fixes, and improvements are welcome. Before opening a PR, please read this guide and [LICENSE.txt](LICENSE.txt).

## Repo layout

- `Launch/` - Native Rust + iced launcher (`Launch/src/` for UI, `Launch/leather-core/` for core logic, `Launch/bootstrap/` for Windows stub, `Launch/packaging/` for installers).
- `companion/` - Per-version Fabric companion mod and bridge shims (`1.21.1` universal 1.21-1.21.11 source, `26.1` through `26.4` ports, and archived `1.8.9`; see [companion/1.21.1/LeatherCompanion/COMPANION.md](companion/1.21.1/LeatherCompanion/COMPANION.md)).
- `LeatherAuthBridge/` - Paper/Spigot server plugin for Leather Network authentication.
- `assets/` - Launcher backgrounds, icons, badges, and dual-signed companion/bridge jars + `versions.json`.
- `tools/` - Dev/release helpers (`sign_mods.py`, `ui-diff/`).

## Building & running locally

### Launcher (Rust)
Requires the Rust stable toolchain (`rustup`):

```bash
cd Launch
cargo test --locked
cargo run -p leather-ui
```

Debug builds automatically enable dev tools for local testing. Do not distribute any binaries you compile.

### Companion Mod & Bridge (Java)
Requires **JDK 21** and **Gradle 8.8** (or `gradlew.bat` on Windows):

```bash
cd companion/1.21.1/LeatherCompanion
gradle build   # Windows: gradlew.bat build
```

Output jar: `companion/1.21.1/LeatherCompanion/build/libs/LeatherCompanion.jar`. Install it alongside `LeatherBridge.jar` in a local instance's `mods/` folder to test. (For Minecraft 26.x, build from `companion/26.x/LeatherCompanion` with JDK 25.)

## AI-assisted contributions (Disclosure required)

We do accept AI-assisted PRs, as long as the change adds actual value and meets our standards:

1. **Use a frontier model.** Stick to Claude, DeepSeek, Gemini, or GPT.
2. **No backend or risky logic.** Do not submit AI-written changes to backend logic, authentication, signing/verification, updater code, or anything else that could put users at risk.
3. **Understand your own code.** You need enough technical knowledge to actually read, understand, and test every line you submit.

If you used any AI tool to write, generate, or refactor any part of your PR, **you must disclose it** in the PR description:

- List which model/tool(s) you used and which files or functions they wrote or edited.
- Unreviewed AI dumps, low-effort slop, or undisclosed AI PRs will be closed.

## Rules & expectations

- **Keep PRs focused.** Fix one bug or add one feature per PR. Do not refactor large files (`lib.rs`, `main.rs`, `LeatherMenuScreen.java`, etc.) into 30 smaller files just for the sake of refactoring.
- **Keep Protected Mechanisms intact.** Under Section 3(b) of [LICENSE.txt](LICENSE.txt), you may locally test or debug auth, entitlements, updater checks, or `--features dev`/`beta` strictly to prepare a good-faith PR, but all gates must remain enabled and intact in your final submission.
- **No binary distribution or standalone re-uploads.** Work in a normal GitHub fork of this repository and do not publish compiled builds or Releases.
- **License & Section 7.** By submitting a PR, you agree to Section 7 of [LICENSE.txt](LICENSE.txt) (copyright/patent license and moral-rights waiver for your contribution).
- **Run tests before opening a PR.** Make sure `cargo test --locked` (or Gradle build for Java changes) passes cleanly.
- **Sign the wall.** Feel free to add your name to [iwashere.txt](iwashere.txt) when you open a PR.

## Reporting security issues

Do **not** open a public GitHub issue for security vulnerabilities. Email `hi@leatherclient.net` directly with reproduction steps so we can fix it and push a LeatherTrust advisory safely.
