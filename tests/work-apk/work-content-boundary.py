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
    for descriptor in (b"WorkingJournalTimeline;", b"WorkingJournalTimeline$Entry;",
                       b"WorkingJournalTimelineView;", b"WorkingJournalTimelineView$1;", b"TestTimelineUi;"):
        reject(lambda:work.verify_work_dex(b"Lorg/glukopapa/v4/lite/working/"+descriptor,r))
    work.verify_work_dex(b"Lorg/glukopapa/v4/lite/working/WorkingJournalReader;",r)
print("PASS ordinary APK content boundary: 60 shared negative cases and clean positives")

net=[("uses-permission",{"name":"android.permission.INTERNET"},[]),
     ("application",{"networkSecurityConfig":"@0x7f010000"},[])]
assert work.work_network_manifest(net,"core")=="0x7f010000"
reject(lambda:work.work_network_manifest(net,"m01"))
reject(lambda:work.work_network_manifest([net[0],("application",{},[])],"core"))
reject(lambda:work.work_network_manifest(net+[("uses-permission",{"name":"android.permission.ACCESS_NETWORK_STATE"},[])],"core"))
r="    resource 0x7f010000 xml/local_xdrip_network\n      () (file) res/xml/local_xdrip_network.xml type=XML"
xml='''E: network-security-config (line=2)
  E: base-config (line=3)
    A: cleartextTrafficPermitted=false
  E: domain-config (line=4)
    A: cleartextTrafficPermitted=true
    E: domain (line=5)
      A: includeSubdomains=false
      T: "127.0.0.1"'''
work.verify_local_network_resource("0x7f010000",r,xml)
reject(lambda:work.verify_local_network_resource("0x7f010001",r,xml))
reject(lambda:work.verify_local_network_resource("0x7f010000",r,xml.replace("127.0.0.1","example.com")))
reject(lambda:work.verify_local_network_resource("0x7f010000",r,xml.replace("cleartextTrafficPermitted=false","cleartextTrafficPermitted=true")))
reject(lambda:work.verify_local_network_resource("0x7f010000",r+"\n (night) (file) res/xml/network.xml type=XML",xml))
print("PASS CORE network constraint: exact numeric loopback resource, other permissions/domains rejected")

# The functional manifest generator includes the non-exported inspection screen.
from xml.etree import ElementTree
from copy import deepcopy
ns="{http://schemas.android.com/apk/res/android}"
manifest=ElementTree.parse(pathlib.Path(__file__).resolve().parents[2]/"core/working/AndroidManifest.xml").getroot()
core=[]
removed={"WorkBackupActivity","WorkModuleInspectionActivity","WorkModuleInstallResult"}
for item in manifest.find("application"):
    if item.tag not in work.COMPONENTS:
        continue
    attrs={key.removeprefix(ns):value for key,value in item.attrib.items()}
    if attrs.get("name","").rsplit(".",1)[-1] not in removed:
        core.append((item.tag,attrs,[]))
core.append(("meta-data",{"name":work.FUNCTIONAL_MARKER,"value":"true"},[]))
for name in ("WorkCoreV2DetailsActivity","WorkFunctionalExportActivity","WorkReadOnlyModuleCheck",
             "WorkMealLinkPickerActivity","WorkJournalLinkActivity"):
    name=work.WORK_ROOT+"working."+name
    core.append(("activity",{"name":name,"exported":"true" if name in work.FUNCTIONAL_EXPLICIT else "false"},[]))
work.verify_functional_manifest([],core,"core")
for mutation in ("missing","duplicate","exported","extra-attr","routing"):
    candidate=deepcopy(core)
    i=next(i for i,(_,attrs,_) in enumerate(candidate) if attrs.get("name")==work.READ_ONLY_MODULE_CHECK)
    if mutation=="missing": candidate.pop(i)
    elif mutation=="duplicate": candidate.append(deepcopy(candidate[i]))
    elif mutation=="exported": candidate[i][1]["exported"]="true"
    elif mutation=="extra-attr": candidate[i][1]["taskAffinity"]="unexpected"
    elif mutation=="routing": candidate[i][2].append(("intent-filter",{},[]))
    reject(lambda:work.verify_functional_manifest([],candidate,"core"))
print("PASS functional module inspection is present, private, and has no extra route")
