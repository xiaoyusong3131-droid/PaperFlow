"""Fail closed if the Android tests did not actually run."""
import sys
from pathlib import Path
from xml.etree import ElementTree as ET

EXPECTED = {
    "com.paperflow.editor.MainActivityStartupTest",
    "com.paperflow.editor.ConversionDeviceTest",
    "com.paperflow.editor.OriginalColorDeviceTest",
    "com.paperflow.editor.OriginalFontImportDeviceTest",
    "com.paperflow.editor.PdfEditorDeviceTest",
    "com.paperflow.editor.ImageCanvasDeviceTest",
}
def verify(root):
    cases = set()
    errors = []
    for path in sorted(Path(root).rglob("*.xml")):
        tree = ET.parse(path)
        for case in tree.iter("testcase"):
            cls, name = case.get("classname", ""), case.get("name", "")
            if cls not in EXPECTED:
                continue
            cases.add((cls, name))
            if any(case.find(tag) is not None for tag in ("failure", "error", "skipped")):
                errors.append(f"{cls}.{name}")
    found = {cls for cls, _ in cases}
    missing = EXPECTED - found
    if missing or errors or len(cases) < 28:
        raise SystemExit(f"Android verification incomplete: {len(cases)} tests; missing={sorted(missing)}; failed/skipped={errors}")
    print(f"Android verification complete: {len(cases)} cases across {len(found)} expected suites.")
if __name__ == "__main__":
    verify(sys.argv[1])
