#!/usr/bin/env python3
import importlib.util
import pathlib
import sys

# Keep the owner builder's clean-check precondition intact.
sys.dont_write_bytecode=True

path=pathlib.Path(__file__).resolve().parents[2]/"tools/verify-work-set.py"
spec=importlib.util.spec_from_file_location("work",path)
work=importlib.util.module_from_spec(spec)
spec.loader.exec_module(work)
work.verify_work_payload(["classes.dex","classes2.dex","assets/core_work.sql","res/xml/local_xdrip_network.xml","AndroidManifest.xml"],"core")
work.verify_work_dex(b"Lorg/glukopapa/v4/lite/working/WorkCoreActivity;", "core")
def reject(call):
    try:call()
    except ValueError:return
    raise AssertionError("Packaging rule failed open")
for r in work.ROLES:
    for path in ("assets/demo_data.json","assets/pack/fixture.csv","res/raw/synthetic-records.json","assets/work/ledger.sqlite","lib/nested.jar","assets/secondary.dex"):
        reject(lambda:work.verify_work_payload(["classes.dex",path],r))
    for s in (b"Lorg/glukopapa/v4/lite/research/iobnumeric/FixtureIob;",b"Lorg/glukopapa/v4/lite/g0/core/ModelInputProvider;",
              b"Lorg/apache/commons/math3/special/Gamma;",b"Lcom/example/GoldenModelInput;"):
        reject(lambda:work.verify_work_dex(b"dex"+s,r))
print("PASS ordinary APK content boundary: 40 shared negative cases and clean positives")
