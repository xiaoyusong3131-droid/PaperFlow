import os
import re
from pathlib import Path
from xml.etree import ElementTree as ET

diag = Path(os.environ["PAPERFLOW_DIAGNOSTICS"])
diag.mkdir(parents=True, exist_ok=True)
project = Path(os.environ["GITHUB_WORKSPACE"]) / (os.environ.get("PAPERFLOW_PROJECT") or ".")
build = os.environ.get("BUILD_OUTCOME", "unknown")
unit = os.environ.get("UNIT_OUTCOME", "unknown")
device = os.environ.get("DEVICE_OUTCOME", "unknown")
candidate = os.environ.get("CANDIDATE_OUTCOME", "unknown")
verified = os.environ.get("VERIFIED_OUTCOME", "unknown")
lines = [
    "# PaperFlow v1.18 build and verification", "",
    f"- APK build: {build}",
    f"- Candidate APK upload: {candidate}",
    f"- JVM tests and Android test compilation: {unit}",
    f"- Android device tests: {device}",
    f"- Verified APK upload: {verified}", "",
]
if verified == "success":
    lines += ["Use the `PaperFlow-APK-v1.18` artifact. All configured gates passed.", ""]
elif candidate == "success":
    lines += ["The APK was compiled and preserved as `PaperFlow-APK-v1.18-UNVERIFIED`.",
              "At least one subsequent verification/upload step did not complete successfully. Do not treat it as verified.", ""]
else:
    lines += ["No successful candidate upload was reported. Check the failing step.", ""]
results = project / "app/build/outputs/androidTest-results"
for path in sorted(results.rglob("*.xml")):
    try:
        tree = ET.parse(path)
    except (OSError, ET.ParseError):
        continue
    for case in tree.iter("testcase"):
        for kind in ("failure", "error"):
            error = case.find(kind)
            if error is not None:
                lines += [f"### {case.get('classname','')}.{case.get('name','')}", "",
                          "```text", (error.get("message") or error.text or kind)[:1800], "```", ""]
for filename in ("static-check.log", "build.log", "unit-test.log", "device-test.log"):
    path = diag / filename
    if not path.is_file():
        continue
    content = path.read_text(encoding="utf-8", errors="replace").splitlines()
    hits = [i for i, line in enumerate(content) if re.search(
        r"\* What went wrong:|^FAILURE:|^e: |error:| FAILED\b|AssertionError|Caused by:", line)]
    if not hits:
        continue
    chosen = set()
    for i in hits[:8]:
        chosen.update(range(max(0, i-1), min(len(content), i+7)))
    lines += [f"## {filename}", "", "```text"]
    lines.extend(content[i][:500] for i in sorted(chosen))
    lines += ["```", ""]
lines += ["Full reports, logs, APK hashes, and emulator diagnostics: `PaperFlow-diagnostics-v1.18`.", ""]
summary = "\n".join(lines)
(diag / "summary.md").write_text(summary, encoding="utf-8")
with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as output:
    output.write(summary + "\n")
print(summary)
