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

if grep -Eq 'android\.graphics\.Insets|WindowInsetsController|WindowInsets\.Type|setDecorFitsSystemWindows' app/src/main/java/com/paperflow/editor/MainActivity.java; then
  echo "API 30 framework references must stay isolated in SystemBarCompat.Api30"
  exit 1
fi
if grep -q 'windowLightNavigationBar' app/src/main/res/values/styles.xml; then
  echo "API 27-only theme attribute must not be used for minSdk 26"
  exit 1
fi
echo "API 26-29 startup compatibility checks: passed"
