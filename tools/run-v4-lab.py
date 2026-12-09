#!/usr/bin/env python3
"""Run existing V4 Lite tests. Inputs are fixed invented fixtures, not a profile."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parent.parent
DIGEST = "1e56d7b058d28b65abd256b8458e3885b674c1d588fa43cd7d1cbb9c7ef2b308"
CGM = ("XdripHttpReaderTest", "V2LoopbackHistoryReviewTest")
CGM_BASE = ROOT / "core/cgm/src/main/java/org/glukopapa/v4/lite/cgm"
CGM_TEST = ROOT / "tests/cgm-v1"


def checked_jar(path):
    if path is None:
        return None
    path = path.resolve()
    with path.open("rb") as source:
        if hashlib.file_digest(source, "sha256").hexdigest() != DIGEST:
            raise ValueError("unexpected Commons Math test dependency digest")
    return path


def step(key, commands, markers):
    lines = []
    for args in commands:
        try:
            result = subprocess.run(args, cwd=ROOT, stdout=subprocess.PIPE,
                                    stderr=subprocess.STDOUT, text=True, timeout=90, check=False)
        except (OSError, subprocess.TimeoutExpired):
            print(f"{key}: command unavailable or timed out", file=sys.stderr)
            return {"id": key, "state": "FAIL", "reason": "run_error"}
        lines.extend(result.stdout.splitlines())
        if result.returncode:
            print(f"{key}:\n" + "\n".join(lines[-30:]), file=sys.stderr)
            return {"id": key, "state": "FAIL", "reason": "nonzero_exit"}
    if not all(any(line.startswith(prefix) for line in lines) for prefix in markers):
        return {"id": key, "state": "FAIL", "reason": "missing_evidence"}
    return {"id": key, "state": "PASS"}


def execute(math):
    results = []
    jdk = Path(os.environ["JAVA_HOME"]) / "bin" if os.environ.get("JAVA_HOME") else None
    java, javac = (str(jdk / "java"), str(jdk / "javac")) if jdk else ("java", "javac")
    with tempfile.TemporaryDirectory(prefix="glucopapa-lab-") as classes:
        results.append(step("CGM_V2_LOOPBACK", [
            [javac, "--release", "17", "--add-modules", "jdk.httpserver", "-d", classes,
             *(CGM_BASE / (name + ".java") for name in ("CgmIntake", "SgvJson", "XdripSgvAdapter", "XdripHttpReader")),
             *(CGM_TEST / (name + ".java") for name in CGM)],
            *([java, "--add-modules", "jdk.httpserver", "-cp", classes, name] for name in CGM),
        ], ("PASS live xDrip receipt time:", "PASS XdripHttpReader ", "PASS V2 count=288 history review ")))
    results.append(step("IOB_REFERENCE", [["bash", "modules/m05/research/numeric/run.sh"]], ("PASS TC-IOB:",)))
    results.append(step("M06_INPUTS", [["bash", "tests/m06-research/run.sh"]], ("PASS 16 M06 input roles",)))
    for key, path, markers in (
        ("COB_REFERENCE", "modules/m04/research/numeric/run.sh", ("PASS TC-COB:",)),
        ("CORE_TO_MODELS", "tests/model-numeric-join/run.sh",
         ("PASS 24 aligned five-input synthetic snapshots", "PASS actual CORE FactService TEST receipts")),
    ):
        results.append(step(key, [["bash", path, str(math)]], markers) if math else
                       {"id": key, "state": "BLOCKED", "reason": "missing_verified_test_dependency"})
    results.append({"id": "M06_NUMERICAL", "state": "BLOCKED", "reason": "no_verified_engine"})
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--math-jar", type=Path, help="Local pinned Commons Math 3.6.1 test dependency")
    args = parser.parse_args()
    try:
        math = checked_jar(args.math_jar)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    rows = execute(math)
    print(json.dumps({"schema": 1, "scope": "SYNTHETIC_HOST_ONLY", "checks": rows}, indent=2))
    return 1 if any(row["state"] == "FAIL" for row in rows) else 0


if __name__ == "__main__":
    sys.exit(main())
