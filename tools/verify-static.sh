#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
src=app/src/main/java/com/paperflow/editor
javac -d "$tmp" tools/ParseSources.java
mapfile -t sources < <(find app/src -name '*.java' | sort)
java -cp "$tmp" ParseSources "${sources[@]}"
javac -encoding UTF-8 -d "$tmp" "$src/PageMath.java" "$src/RenderGate.java" "$src/LayoutMode.java" tools/RegressionChecks.java
java -cp "$tmp" com.paperflow.editor.RegressionChecks
