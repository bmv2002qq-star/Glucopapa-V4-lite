#!/usr/bin/env python3
"""Synthetic CLI regression for the xDrip input preflight. No Android or keys."""
import json
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
GOOD = {
    "package": "com.eveningoutpost.dexdrip",
    "authority": "com.eveningoutpost.dexdrip.contentprovider",
    "signerSha256": "a" * 64,
    "versionCode": "123",
    "versionName": "synthetic-1",
    "apkSha256": "b" * 64,
}
ENV = {
    "WORK_XDRIP_SIGNER_SHA256": GOOD["signerSha256"],
    "WORK_XDRIP_VERSION_CODE": GOOD["versionCode"],
    "WORK_XDRIP_VERSION_NAME": GOOD["versionName"],
    "WORK_XDRIP_APK_SHA256": GOOD["apkSha256"],
}

def main():
    good = json.dumps(GOOD)
    cases = [("exact", good, ENV, 0), ("all inputs missing", good, {}, 2)]
    for var in ENV:
        cases.append(("missing " + var, good, {k: v for k, v in ENV.items() if k != var}, 2))
        cases.append(("altered " + var, good, {**ENV, var: "wrong"}, 2))
    for field, value in (
        ("package", "wrong.package"),
        ("authority", "wrong.provider"),
        ("versionCode", 123),
        ("versionCode", "0123"),
        ("apkSha256", "0" * 64),
        ("signerSha256", "0" * 64),
        ("extra", "unexpected"),
    ):
        cases.append(("invalid " + field, json.dumps({**GOOD, field: value}), ENV, 2))
    cases += [
        ("duplicate field", '{"package":"other",' + good[1:], ENV, 2),
        ("incomplete approved profile", json.dumps({k:v for k,v in GOOD.items() if k!="apkSha256"}), ENV, 2),
        ("oversized", "[" * 5000, ENV, 2),
        ("invalid JSON", "{malformed", ENV, 2),
        ("missing file", None, ENV, 2),
    ]
    with tempfile.TemporaryDirectory(prefix="xdrip-preflight-") as tmp:
        profile = Path(tmp) / "synthetic.json"
        for label, text, env, expected in cases:
            if text is None:
                profile.unlink(missing_ok=True)
            else:
                profile.write_text(text, encoding="utf-8")
            run = subprocess.run([sys.executable, str(HERE / "check_xdrip_build_inputs.py"), str(profile)],
                                 env=env, capture_output=True, timeout=15)
            if run.returncode != expected:
                raise RuntimeError(f"{label}: expected {expected}, got {run.returncode}")
            output = run.stdout + run.stderr
            if any(GOOD[k].encode() in output for k in ("signerSha256","apkSha256")):
                raise RuntimeError(f"{label}: unexpected fingerprint in output")
    print(f"GP163 XDRIP INPUT REGRESSION PASS: {len(cases)}/{len(cases)} synthetic cases")

if __name__ == "__main__":
    main()
