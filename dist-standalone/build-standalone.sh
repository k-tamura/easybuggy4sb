#!/usr/bin/env bash
#
# Build standalone, Java-included distribution bundles of EasyBuggy Boot.
#
# Produces (under dist-standalone/out/):
#   easybuggy-boot-standalone-linux-x64.tar.gz    (bundled Temurin JRE 8, run.sh)
#   easybuggy-boot-standalone-windows-x64.zip     (bundled Temurin JRE 8, run.bat)
#
# The war is built with Maven if available, otherwise via the Docker Maven image
# (maven:3.8-eclipse-temurin-8), so no local Java/Maven is required.
#
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/.." && pwd)"
OUT="$HERE/out"
WORK="$HERE/work"
JRE_FEATURE=8          # Java 8
JRE_IMPL=hotspot

rm -rf "$WORK" "$OUT"
mkdir -p "$WORK" "$OUT"

# ------------------------------------------------------------------
# 1. Build the executable war (target/ROOT.war)
# ------------------------------------------------------------------
echo "==> Building ROOT.war ..."
if command -v mvn >/dev/null 2>&1; then
  ( cd "$REPO" && mvn -B clean package -Dmaven.test.skip=true )
elif command -v docker >/dev/null 2>&1; then
  docker run --rm -v "$REPO":/opt/easybuggy4sb -w /opt/easybuggy4sb \
    maven:3.8-eclipse-temurin-8 mvn -B clean package -Dmaven.test.skip=true
else
  echo "ERROR: neither 'mvn' nor 'docker' found; cannot build the war." >&2
  exit 1
fi

WAR="$REPO/target/ROOT.war"
[ -f "$WAR" ] || { echo "ERROR: $WAR not found after build." >&2; exit 1; }
echo "    war: $WAR ($(du -h "$WAR" | cut -f1))"

# ------------------------------------------------------------------
# 2. Helper: download a Temurin JRE 8 from the Adoptium API
#    args: <os> <arch> <ext> <dest-archive>
# ------------------------------------------------------------------
download_jre() {
  local os="$1" arch="$2" ext="$3" dest="$4"
  local url="https://api.adoptium.net/v3/binary/latest/${JRE_FEATURE}/ga/${os}/${arch}/jre/${JRE_IMPL}/normal/eclipse"
  echo "==> Downloading Temurin JRE ${JRE_FEATURE} (${os}/${arch}) ..."
  curl -fL --retry 3 -o "$dest" "$url"
}

# ------------------------------------------------------------------
# 3. Assemble one bundle
#    args: <os> <arch> <jre-ext> <launcher> <package-kind>
# ------------------------------------------------------------------
make_bundle() {
  local os="$1" arch="$2" ext="$3" launcher="$4" kind="$5"
  local name="easybuggy-boot-standalone-${os}-${arch}"
  local dir="$WORK/$name"
  echo "==> Assembling $name ..."
  rm -rf "$dir"; mkdir -p "$dir/jre"

  # JRE
  local arc="$WORK/jre-${os}-${arch}.${ext}"
  download_jre "$os" "$arch" "$ext" "$arc"
  if [ "$ext" = "tar.gz" ]; then
    tar -xzf "$arc" --strip-components=1 -C "$dir/jre"
  else
    local tmp="$WORK/jre-unzip-${os}-${arch}"; rm -rf "$tmp"; mkdir -p "$tmp"
    unzip -q "$arc" -d "$tmp"
    # strip the single top-level folder
    local inner; inner="$(find "$tmp" -maxdepth 1 -mindepth 1 -type d | head -n1)"
    cp -a "$inner"/. "$dir/jre"/
    rm -rf "$tmp"
  fi

  # payload
  cp "$WAR" "$dir/ROOT.war"
  cp "$HERE/README.txt" "$dir/README.txt"
  cp "$HERE/$launcher" "$dir/$launcher"
  [ "$launcher" = "run.sh" ] && chmod +x "$dir/run.sh"
  chmod +x "$dir/jre/bin/"* 2>/dev/null || true

  # package
  if [ "$kind" = "targz" ]; then
    ( cd "$WORK" && tar -czf "$OUT/$name.tar.gz" "$name" )
    echo "    -> $OUT/$name.tar.gz ($(du -h "$OUT/$name.tar.gz" | cut -f1))"
  else
    ( cd "$WORK" && zip -qr "$OUT/$name.zip" "$name" )
    echo "    -> $OUT/$name.zip ($(du -h "$OUT/$name.zip" | cut -f1))"
  fi
}

# ------------------------------------------------------------------
# 4. Build the two requested targets
# ------------------------------------------------------------------
make_bundle linux   x64 tar.gz run.sh  targz
make_bundle windows x64 zip    run.bat zip

echo
echo "Done. Artifacts in: $OUT"
ls -lh "$OUT"
