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

# Personal CORE/M02/M03 surfaces must be present together; M01 remains ordinary.
def base_entry(role):
    return [("activity",{"name":work.WORK_ACTIVITY[role],"exported":"true"},[])] + [
        ("meta-data",{"name":work.WORK_ROOT+"work."+k,"value":v},[])
        for k,v in (("module",role),("apiMin","1"),("apiMax","1"))] + (
        [("activity",{"name":work.WORK_ROOT+"working.MealPlanActivity","exported":"false"},[])] if role=="m02" else [])

def provider(name,authority):
    return ("provider",{"name":name,"authorities":authority,"exported":"true","grantUriPermissions":"false"},[])

queries=[("queries",{},[("provider",{"authorities":work.WORK_ROOT+"core."+p},[])
                         for p in ("offer","receipts","attempts")])]
for role in work.ROLES:
    plain=deepcopy(core) if role=="core" else base_entry(role)
    personal=deepcopy(plain)
    root=queries if role in ("m02","m03") else []
    if role in work.PERSONAL_ROLES:
        marker=work.PERSONAL_CORE_MARKER if role=="core" else work.PERSONAL_ENTRY_MARKER
        personal+= [("meta-data",{"name":marker,"value":"true"},[]),provider(*work.personal_provider(role))]
        if role=="core":
            personal.append(("activity",{"name":work.PERSONAL_ACTIVITY,"exported":"false"},[]))
    work.verify_functional_manifest(root,personal,role,personal_recovery=True)
    if role not in work.PERSONAL_ROLES:
        reject(lambda:work.verify_functional_manifest(root,personal+[provider(*work.personal_provider("m02"))],role,personal_recovery=True))
        continue
    reject(lambda:work.verify_functional_manifest(root,plain,role,personal_recovery=True))
    reject(lambda:work.verify_functional_manifest(root,personal,role))
    qa_marker=work.RECOVERY_MARKER if role=="core" else work.ATTEMPT_MARKER
    fakeqa=deepcopy(personal)
    next(attrs for tag,attrs,_ in fakeqa if tag=="meta-data" and attrs.get("name")==marker)["name"]=qa_marker
    reject(lambda:work.verify_functional_manifest(root,fakeqa,role,personal_recovery=True))
    for field,value in (("authorities",work.WORK_ROOT+"m01.recovery"),("grantUriPermissions","true"),
                        ("name",work.ATTEMPT_PROVIDER),("exported","false")):
        mutated=deepcopy(personal)
        next(attrs for tag,attrs,_ in mutated if attrs.get("name")==work.personal_provider(role)[0])[field]=value
        reject(lambda:work.verify_functional_manifest(root,mutated,role,personal_recovery=True))
    if role=="core":
        mutated=deepcopy(personal)
        next(attrs for tag,attrs,_ in mutated if attrs.get("name")==work.PERSONAL_ACTIVITY)["exported"]="true"
        reject(lambda:work.verify_functional_manifest(root,mutated,role,personal_recovery=True))
    else:
        reject(lambda:work.verify_functional_manifest([],personal,role,personal_recovery=True))
print("PASS exact personal recovery role manifests reject ordinary/QA/mixed surfaces and an exported restore UI")

# Exercise the set-level verifier with synthetic aapt2/SDK outputs, not real APK signatures.
# Each replacement retains its expected role, signer, and version in the mocked SDK.
import hashlib
import tempfile
import zipfile
from unittest.mock import patch

def xmltree(node,indent=1):
    tag,attrs,children=node
    pad=" "*indent
    return "\n".join([f"{pad}E: {tag} (line=1)"]+
        [f'{pad} A: http://schemas.android.com/apk/res/android:{k}(0x1)="{v}"' for k,v in attrs.items()]+
        [xmltree(child,indent+2) for child in children])

def whole_manifest(role,mode):
    app=deepcopy(core) if role=="core" else base_entry(role)
    if role=="core":
        for tag,attrs,children in app:
            if tag=="provider":
                attrs.update(authorities=work.WORK_PROVIDERS[attrs["name"]],grantUriPermissions="false")
    for tag,attrs,children in app:
        if attrs.get("name")==work.WORK_ACTIVITY[role]:
            children.append(("intent-filter",{},[
                ("action",{"name":"android.intent.action.MAIN"},[]),
                ("category",{"name":"android.intent.category.LAUNCHER"},[])]))
    added_queries=[]
    if role in work.PERSONAL_ROLES and mode!="plain":
        if mode=="personal":
            marker=work.PERSONAL_CORE_MARKER if role=="core" else work.PERSONAL_ENTRY_MARKER
            app.append(provider(*work.personal_provider(role)))
            if role=="core":app.append(("activity",{"name":work.PERSONAL_ACTIVITY,"exported":"false"},[]))
        else:
            marker=work.RECOVERY_MARKER if role=="core" else work.ATTEMPT_MARKER
            if role=="core":
                app.append(provider(work.ATTEMPT_PROVIDER,work.ATTEMPT_AUTHORITY))
                app.append(("activity",{"name":work.RECOVERY_ACTIVITY,"exported":"false"},[]))
        app.append(("meta-data",{"name":marker,"value":"true"},[]))
        if role!="core":added_queries=queries
    return xmltree(("manifest",{},[("application",{},app),*added_queries]))

expected={"purpose":"owner-approved-pins","declaredSourceCommit":"1"*40,
          "components":{r:{"versionCode":2,"certificateSha256":f"{i:064x}"}
                        for i,r in enumerate(work.ROLES,1)}}
def run_set(modes,missing=None):
    seen={}
    def mock_sig(apk,role,signer,tools,**flags):
        assert signer==expected["components"][role]["certificateSha256"]
        seen[role]=flags
        return hashlib.sha256(apk.read_bytes()).hexdigest()
    def mock_manifest(*args):
        role=args[-1].stem
        if "badging" in args:return f"package: name='{work.gate.PACKAGE[role]}' versionCode='2' versionName='0.1.2'"
        assert "xmltree" in args
        return whole_manifest(role,modes.get(role,"personal"))
    with tempfile.TemporaryDirectory() as tmp:
        folder=pathlib.Path(tmp)
        for role in work.ROLES:
            classes=set(work.REQUIRED_FUNCTIONAL_CORE_DEX) if role=="core" else set()
            required=work.PERSONAL_CORE_CLASSES if role=="core" else work.PERSONAL_ENTRY_CLASSES if role in ("m02","m03") else ()
            classes.update(b"/"+c.encode()+b";" for c in required if c!=missing)
            peers=[r for r in work.ROLES if (r!="core" if role=="core" else r=="core")]
            pins=[expected["components"][r]["certificateSha256"].encode() for r in peers]
            with zipfile.ZipFile(folder/(role+".apk"),"w") as z:
                z.writestr("classes.dex",b"\n".join(sorted(classes)+pins))
        with patch.object(work.gate,"check",side_effect=mock_sig),patch.object(work.gate,"cmd",side_effect=mock_manifest):
            value=work.inspect(folder,expected,pathlib.Path("/fixture-sdk"),personal_recovery=True)
    assert all(flags["personal_recovery"]==(role in work.PERSONAL_ROLES) for role,flags in seen.items())
    assert value["scope"]=="personal-recovery-package-identity"

run_set({})
for role in work.PERSONAL_ROLES:
    for mode in ("plain","qa"):
        reject(lambda:run_set({role:mode}))
for name in ("PersonalRecoveryRestoreActivity","PersonalRecoveryEntryProvider","PersonalRecoveryPeerContract"):
    reject(lambda:run_set({},missing=name))
print("PASS exact four-package identity fixture rejects same-pin ordinary/QA replacements and missing required DEX routes")
