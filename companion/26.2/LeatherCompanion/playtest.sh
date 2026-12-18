#!/usr/bin/env bash
# Automated in-game smoke test for the Leather Companion mod.
#
# Builds both jars, stages an isolated test instance (only Fabric API + our two jars, so the
# operator's own mods can't influence the result), loads a world and lets the mod walk every menu
# tab and toggle every HUD module on and off. The game quits by itself and prints a PASS/FAIL line.
#
# Usage: ./playtest.sh [instance-name]     (default: "26.2 playtest")
# Requires: JAVA_HOME pointing at a JDK 25, a 26.2 install in the Leather Client data dir.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="${LEATHERCLIENT_HOME:-$HOME/.local/share/LeatherClient}"
INSTANCE="${1:-26.2 playtest}"
INST="$ROOT/instances/$INSTANCE"
JAVA="${JAVA_HOME:-/usr/lib/jvm/java-25-openjdk}/bin/java"
GRADLE="${GRADLE_BIN:-gradle}"

echo "== building LeatherBridge + LeatherCompanion"
"$GRADLE" -p "$HERE/../LeatherBridge" build -x test --console=plain -q
cp "$HERE/../LeatherBridge/build/libs/LeatherBridge.jar" "$HERE/libs/LeatherBridge.jar"
"$GRADLE" -p "$HERE" build -x test --console=plain -q

echo "== staging $INST"
mkdir -p "$INST/mods"
cp "$HERE/../LeatherBridge/build/libs/LeatherBridge.jar" "$INST/mods/"
cp "$HERE/build/libs/LeatherCompanion.jar" "$INST/mods/"
find "$INST/mods" -name 'fabric-api-*.jar' | grep -q . || \
  cp "$ROOT/instances/26.2 leather/mods"/fabric-api-*.jar "$INST/mods/" 2>/dev/null || true

if [ -d "$INST/saves/New World" ]; then
  WORLD="New World"
else
  WORLD="$(ls "$INST/saves" 2>/dev/null | head -1 || true)"
fi
[ -n "${WORLD:-}" ] || { echo "No world in $INST/saves - create one first." >&2; exit 1; }

echo "== launching playtest (world: $WORLD)"
CP="$(python3 - "$ROOT" <<'PY'
import json, os, sys
root = sys.argv[1]
lib = os.path.join(root, 'libraries')

def merge(vid):
    d = json.load(open(os.path.join(root, 'versions', vid, vid + '.json')))
    base = merge(d['inheritsFrom']) if 'inheritsFrom' in d else {'libraries': []}
    base['libraries'] = base['libraries'] + d.get('libraries', [])
    return base

entries = []
for l in merge('26.2-fabric')['libraries']:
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
entries.append(os.path.join(root, 'versions', '26.2', '26.2.jar'))
print(':'.join(entries))
PY
)"

set +e
"$JAVA" -Xmx2G \
  -Djava.library.path="$ROOT/versions/26.2/natives" \
  -Dorg.lwjgl.librarypath="$ROOT/versions/26.2/natives" \
  -Dfabric.gameVersion=26.2 \
  -Dleather.playtest=1 \
  -cp "$CP" \
  net.fabricmc.loader.impl.launch.knot.KnotClient \
  --gameDir "$INST" \
  --assetsDir "$ROOT/assets" \
  --assetIndex 32 \
  --version 26.2 \
  --versionType release \
  --username DevTest \
  --uuid 00000000000000000000000000000000 \
  --accessToken 0 \
  --userType legacy \
  --graphicsBackend opengl \
  --quickPlaySingleplayer "$WORLD" 2>&1 | tee /tmp/leather-playtest.log | grep -E 'LEATHER_PLAYTEST|Error rendering module'
set -e

grep -q '\[LEATHER_PLAYTEST\] PASS' /tmp/leather-playtest.log
