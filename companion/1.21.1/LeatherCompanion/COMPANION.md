# LeatherCompanion

The in-game companion mod (`LeatherCompanion/`) and its compatibility bridges (`LeatherBridge/`, `LeatherBridge-1.8.9/`).

## Minecraft versions & bridges

LeatherCompanion shares one codebase and uses a bridge jar (`LeatherBridge`) so the same mod can target different Minecraft mapping/rendering versions without rewriting everything from scratch.

- **1.21.1:** Default Gradle build (`LeatherCompanion/build.gradle`) with `LeatherBridge/`.
- **26.x (26.1 - 26.4):** Separate per-version ports (built with Gradle 9 + JDK 25 for Loom 1.19).
- **1.8.9:** **1.8.9 support is ABSOLUTELY cooked.** It does not currently build from source (`build-1.8.9.gradle` targets Java 8 + an old `fabric-loom 1.7-SNAPSHOT`, while shared `src/main/java` uses Java 16+ syntax, `src/1.8.9/java` isn't wired into the source set, and `bridge-src/` is missing). The working 1.8.9 jar shipped with the launcher is an archived prebuilt copy. If you care about 1.8.9 that much, feel free to PR a fix, otherwise leave it alone, the current jar works.

## Building (1.21.1)

Requires **JDK 21** and **Gradle 8.8** (or `gradlew.bat` on Windows):

```bash
cd LeatherCompanion
gradle build   # Windows: gradlew.bat build
```

Output jar: `LeatherCompanion/build/libs/LeatherCompanion.jar`.

Make sure the matching bridge jar is present in `LeatherCompanion/libs/LeatherBridge.jar` when building, and installed alongside `LeatherCompanion.jar` in your instance's `mods/` folder when testing.

## Where things live

- **In-game menu & HUD:** `src/main/java/com/leatherclient/mod/gui/` and `hud/`
- **Leather Network (friends, parties, cosmetics, SSE):** `src/main/java/com/leatherclient/mod/network/LeatherNetworkClient.java`
- **DogeGage Chat (DCP):** `src/main/java/com/leatherclient/mod/dcp/`
- **Modrinth in-game browser:** `src/main/java/com/leatherclient/mod/browse/`
- **Mixins:** `src/main/java/com/leatherclient/mod/mixin/`
