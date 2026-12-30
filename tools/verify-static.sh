#!/usr/bin/env bash
set -euo pipefail
export LANG=C.UTF-8
export LC_ALL=C.UTF-8
cd "$(dirname "$0")/.."
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
src=app/src/main/java/com/paperflow/editor
javac --release 17 -encoding UTF-8 -d "$tmp" tools/ParseSources.java
mapfile -t sources < <(find app/src -name '*.java' | sort)
java -cp "$tmp" ParseSources "${sources[@]}"
javac --release 17 -encoding UTF-8 -d "$tmp" "$src/PageMath.java" "$src/RenderGate.java" "$src/LayoutMode.java" "$src/ImageTransform.java" "$src/OriginalTextFit.java" "$src/TextBlockLayout.java" tools/RegressionChecks.java app/src/test/java/com/paperflow/editor/ImageTransformChecks.java app/src/test/java/com/paperflow/editor/OriginalTextFitChecks.java app/src/test/java/com/paperflow/editor/TextBlockLayoutChecks.java
java -cp "$tmp" com.paperflow.editor.RegressionChecks
java -cp "$tmp" com.paperflow.editor.ImageTransformChecks
java -cp "$tmp" com.paperflow.editor.OriginalTextFitChecks
java -cp "$tmp" com.paperflow.editor.TextBlockLayoutChecks

if grep -Eq 'android\.graphics\.Insets|WindowInsetsController|WindowInsets\.Type|setDecorFitsSystemWindows' app/src/main/java/com/paperflow/editor/MainActivity.java; then
  echo "API 30 framework references must stay isolated in SystemBarCompat.Api30"
  exit 1
fi
if grep -q 'windowLightNavigationBar' app/src/main/res/values/styles.xml; then
  echo "API 27-only theme attribute must not be used for minSdk 26"
  exit 1
fi
if grep -q 'window.getInsetsController' app/src/main/java/com/paperflow/editor/SystemBarCompat.java; then
  echo "Avoid Window.getInsetsController during Activity startup"
  exit 1
fi
content_line=$(grep -n 'setContentView(root)' app/src/main/java/com/paperflow/editor/MainActivity.java | cut -d: -f1)
configure_line=$(grep -n 'SystemBarCompat.configure(this,root' app/src/main/java/com/paperflow/editor/MainActivity.java | cut -d: -f1)
if [[ -z "$content_line" || -z "$configure_line" || "$content_line" -ge "$configure_line" ]]; then
  echo "setContentView(root) must precede SystemBarCompat.configure()"
  exit 1
fi
echo "API 26-29 startup compatibility checks: passed"
echo "DecorView startup ordering checks: passed"

javac --release 17 -encoding UTF-8 -d "$tmp" "$src/OnlineFontSource.java" tools/OnlineFontChecks.java
java -cp "$tmp" com.paperflow.editor.OnlineFontChecks

javac --release 17 -encoding UTF-8 -d "$tmp" "$src/ConversionGeometry.java" "$src/ConversionSession.java" "$src/LayoutMode.java" "$src/WorkbenchLayout.java" "$src/DocxPackage.java" app/src/test/java/com/paperflow/editor/ConversionChecks.java
java -cp "$tmp" com.paperflow.editor.ConversionChecks
