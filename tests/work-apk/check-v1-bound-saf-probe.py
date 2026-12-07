"""Compare ordinary and disposable V1 SAF APKs using their actual packaged bytes."""
import importlib.util
from pathlib import Path
import re
import sys
import zipfile

sys.dont_write_bytecode = True
spec = importlib.util.spec_from_file_location(
    "attempt_gate", Path(__file__).resolve().parents[2] / "tools/check-attempt-bundle.py")
gate = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gate)
ROUTE = "Подготовить восстановление".encode("utf-8")
CONFIRM = "Заменить журнал".encode("utf-8")


def require(condition, message):
    if not condition:
        raise ValueError(message)


def inspect(path, role, tools, bound, restore=False):
    xml = gate.gate.cmd(tools / "aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", path)
    gate.markers(xml, role, bound)
    signed = gate.gate.cmd(tools / "apksigner", "verify", "--print-certs", path)
    certs = gate.gate.SIGNER.findall(signed)
    require(len(certs) == 1, "Expected a unique certificate: " + role)
    gate.gate.check(path, role, certs[0], tools)
    with zipfile.ZipFile(path) as z:
        dex = b"".join(z.read(p) for p in z.namelist() if re.fullmatch(r"classes[0-9]*\.dex", p))
    # The confirmation implementation can be present but is unreachable in ordinary CORE;
    # its compiled entry route and protected bound provider must both be absent there.
    require((ROUTE in dex) == restore, "Wrong restore entry point: " + role)
    if restore:
        require(CONFIRM in dex, "Missing explicit replacement confirmation")
    return certs[0], dex


def main(ordinary, trial, tools):
    ordinary_cert, _ = inspect(ordinary, "core", tools, bound=False)
    inspected = {r: inspect(trial / (r + ".apk"), r, tools, bound=True, restore=(r == "core"))
                 for r in gate.gate.PACKAGE}
    require(len({cert for cert, _ in inspected.values()}) == 4, "Expected separate role keys")
    require(ordinary_cert == inspected["core"][0], "Mode comparison requires the same test signer")
    for role, (_, dex) in inspected.items():
        peers = set(inspected) - {"core"} if role == "core" else {"core"}
        require(all(inspected[peer][0].encode("ascii") in dex for peer in peers),
                "Wrong peer pins: " + role)
    print("PASS ordinary CORE has neither replacement entry nor bound provider")
    print("PASS isolated V1 CORE has bound provider and actual materialized SAF route; all peer pins match")
    print("PASS no installer or V2 markers; all APK signatures and package identities verified")


if __name__ == "__main__":
    main(*map(Path, sys.argv[1:]))
