#!/bin/sh
# Minimal Maven wrapper: downloads the Maven distribution named in
# .mvn/wrapper/maven-wrapper.properties and runs it.
# Regenerate with the official wrapper any time: `mvn wrapper:wrapper`.
set -eu

BASE_DIR=$(cd "$(dirname "$0")" && pwd)
PROPS="$BASE_DIR/.mvn/wrapper/maven-wrapper.properties"
URL=$(sed -n 's/^distributionUrl=//p' "$PROPS" | tr -d '\r')
[ -n "$URL" ] || { echo "distributionUrl missing in $PROPS" >&2; exit 1; }

NAME=$(basename "$URL" -bin.zip)
DIST_DIR="${MAVEN_USER_HOME:-$HOME/.m2}/wrapper/dists/$NAME"
MVN_HOME="$DIST_DIR/$NAME"

if [ ! -x "$MVN_HOME/bin/mvn" ]; then
  echo "Downloading $URL" >&2
  mkdir -p "$DIST_DIR"
  TMP="$DIST_DIR/download.zip"
  if command -v curl >/dev/null 2>&1; then
    curl -fsSL -o "$TMP" "$URL"
  elif command -v wget >/dev/null 2>&1; then
    wget -q -O "$TMP" "$URL"
  else
    echo "curl or wget is required" >&2; exit 1
  fi
  if command -v unzip >/dev/null 2>&1; then
    unzip -q -o "$TMP" -d "$DIST_DIR"
  else
    (cd "$DIST_DIR" && jar xf "$TMP")
    chmod +x "$MVN_HOME/bin/mvn"
  fi
  rm -f "$TMP"
fi

export MAVEN_PROJECTBASEDIR="$BASE_DIR"
exec "$MVN_HOME/bin/mvn" "$@"
