#!/usr/bin/env sh
# Small Gradle bootstrap launcher. It pins the Gradle distribution declared by this project
# and avoids requiring a separately checked-in wrapper JAR.
set -eu

APP_HOME=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
GRADLE_VERSION="8.11.1"
GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"
BOOTSTRAP_DIR="$GRADLE_USER_HOME/rf-antenna-analyzer-bootstrap"
GRADLE_HOME="$BOOTSTRAP_DIR/gradle-$GRADLE_VERSION"
GRADLE_ZIP="$BOOTSTRAP_DIR/gradle-$GRADLE_VERSION-bin.zip"

if [ ! -x "$GRADLE_HOME/bin/gradle" ]; then
    mkdir -p "$BOOTSTRAP_DIR"
    if [ ! -f "$GRADLE_ZIP" ]; then
        if command -v curl >/dev/null 2>&1; then
            curl --fail --location --retry 3 --output "$GRADLE_ZIP" \
                "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip"
        elif command -v wget >/dev/null 2>&1; then
            wget -O "$GRADLE_ZIP" \
                "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip"
        else
            echo "Erro: instale curl ou wget para baixar Gradle $GRADLE_VERSION." >&2
            exit 1
        fi
    fi
    if ! command -v unzip >/dev/null 2>&1; then
        echo "Erro: instale unzip para extrair Gradle $GRADLE_VERSION." >&2
        exit 1
    fi
    unzip -q -o "$GRADLE_ZIP" -d "$BOOTSTRAP_DIR"
fi

exec "$GRADLE_HOME/bin/gradle" -p "$APP_HOME" "$@"
