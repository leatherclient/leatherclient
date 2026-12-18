#!/usr/bin/env bash
# Automated in-game smoke test for the Leather Companion mod.
#
# Builds both jars, stages an isolated test instance (only Fabric API + our two jars, so the
# operator's own mods can't influence the result), loads a world and lets the mod walk every menu
# tab and toggle every HUD module on and off. The game quits by itself and prints a PASS/FAIL line.
#
# Usage: ./playtest.sh [instance-name]
#   MC_VERSION=26.4 ./playtest.sh          # pick the Minecraft version (default: 26.4)
#   ./playtest.sh "26.4 playtest"          # pick the instance (default: "$MC_VERSION playtest")
# Requires: JAVA_HOME pointing at a JDK 25, that Minecraft version installed in the Leather Client
# data dir, and a world in the instance's saves/ directory.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="${LEATHERCLIENT_HOME:-$HOME/.local/share/LeatherClient}"
MC_VERSION="${MC_VERSION:-26.4}"
INSTANCE="${1:-$MC_VERSION playtest}"
INST="$ROOT/instances/$INSTANCE"
JAVA="${JAVA_HOME:-/usr/lib/jvm/java-25-openjdk}/bin/java"
GRADLE="${GRADLE_BIN:-gradle}"
VERSION_JSON="$ROOT/versions/$MC_VERSION/$MC_VERSION.json"

[ -f "$VERSION_JSON" ] || { echo "Minecraft $MC_VERSION is not installed in $ROOT/versions" >&2; exit 1; }

echo "== building LeatherBridge + LeatherCompanion"
"$GRADLE" -p "$HERE/../LeatherBridge" build -x test --console=plain -q
cp "$HERE/../LeatherBridge/build/libs/LeatherBridge.jar" "$HERE/libs/LeatherBridge.jar"
"$GRADLE" -p "$HERE" build -x test --console=plain -q

echo "== staging $INST"
mkdir -p "$INST/mods"
cp "$HERE/../LeatherBridge/build/libs/LeatherBridge.jar" "$INST/mods/"
cp "$HERE/build/libs/LeatherCompanion.jar" "$INST/mods/"
if ! find "$INST/mods" -name 'fabric-api-*.jar' | grep -q .; then
  FABRIC_VERSION="$(grep '^fabric_version=' "$HERE/gradle.properties" | cut -d= -f2)"
  FABRIC_API="$(find "$HOME/.gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/fabric-api/$FABRIC_VERSION" \
    -name '*.jar' 2>/dev/null | grep -v sources | head -1 || true)"
  [ -n "$FABRIC_API" ] && cp "$FABRIC_API" "$INST/mods/" || echo "warning: Fabric API $FABRIC_VERSION not found in the Gradle cache" >&2
fi

if [ -d "$INST/saves/New World" ]; then
  WORLD="New World"
else
  WORLD="$(ls "$INST/saves" 2>/dev/null | head -1 || true)"
fi
[ -n "${WORLD:-}" ] || { echo "No world in $INST/saves - create one first." >&2; exit 1; }

ASSET_INDEX="$(python3 -c "import json,sys;print(json.load(open(sys.argv[1]))['assetIndex']['id'])" "$VERSION_JSON")"

echo "== launching playtest (Minecraft $MC_VERSION, world: $WORLD)"
CP="$(python3 - "$ROOT" "$MC_VERSION" <<'PY'
import json, os, sys
root, mc_version = sys.argv[1], sys.argv[2]
lib = os.path.join(root, 'libraries')

def merge(vid):
    d = json.load(open(os.path.join(root, 'versions', vid, vid + '.json')))
    base = merge(d['inheritsFrom']) if 'inheritsFrom' in d else {'libraries': []}
    base['libraries'] = base['libraries'] + d.get('libraries', [])
    return base

entries = []
for l in merge(mc_version + '-fabric')['libraries']:
    name = l.get('name')
    if not name:
        continue
    parts = name.split(':')
    group, artifact, version = parts[0], parts[1], parts[2]
    classifier = parts[3] if len(parts) > 3 else None
    fn = f"{artifact}-{version}" + (f"-{classifier}" if classifier else "") + ".jar"
    path = os.path.join(lib, group.replace('.', '/'), artifact, version, fn)
    if os.path.exists(path):
        entries.append(path)
entries.append(os.path.join(root, 'versions', mc_version, mc_version + '.jar'))
print(':'.join(entries))
PY
)"

set +e
"$JAVA" -Xmx2G \
  -Djava.library.path="$ROOT/versions/$MC_VERSION/natives" \
  -Dorg.lwjgl.librarypath="$ROOT/versions/$MC_VERSION/natives" \
  -Dfabric.gameVersion="$MC_VERSION" \
  -Dleather.playtest=1 \
  -cp "$CP" \
  net.fabricmc.loader.impl.launch.knot.KnotClient \
  --gameDir "$INST" \
  --assetsDir "$ROOT/assets" \
  --assetIndex "$ASSET_INDEX" \
  --version "$MC_VERSION" \
  --versionType release \
  --username DevTest \
  --uuid 00000000000000000000000000000000 \
  --accessToken 0 \
  --userType legacy \
  --graphicsBackend opengl \
  --quickPlaySingleplayer "$WORLD" 2>&1 | tee /tmp/leather-playtest.log | grep -E 'LEATHER_PLAYTEST|Error rendering module'
set -e

grep -q '\[LEATHER_PLAYTEST\] PASS' /tmp/leather-playtest.log
