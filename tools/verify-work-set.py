#!/usr/bin/env python3
"""Record and recheck exact V4 Lite APK identities. Not signing or release authorization."""
import argparse
import hashlib
import importlib.util
import json
import pathlib
import re
import sys
import zipfile

ROOT=pathlib.Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location("work_apk_gate",ROOT/"tests/work-apk/check.py")
gate=importlib.util.module_from_spec(spec);spec.loader.exec_module(gate)
ROLES=tuple(gate.PACKAGE)
HEX40=re.compile("[0-9a-f]{40}")
QA_UI=tuple(x.encode() for x in (
    "Подготовить восстановление","Проверить файл модуля","Запросить установку Android"))

# Namespaces known to be debug fixtures or research/test code, never runtime WORK classes.
EXCLUDED_RESEARCH_DEX=tuple(s.encode() for s in (
    "Lorg/glukopapa/v4/lite/g0/", "Lorg/glukopapa/v4/lite/research/",
    "Lorg/apache/commons/math3/", "/GoldenModelInput;", "/CoreSeedNumericalProof;"))
EXCLUDED_TIMELINE_DEX=re.compile(rb"Lorg/glukopapa/v4/lite/working/(?:WorkingJournalTimeline(?:View)?|TestTimelineUi)(?:[;$])")
EXCLUDED_PRIVATE_ASSET=re.compile(r"(?:^|/)(?:demo|fixture|synthetic|testdata)(?:[._/-]|$)",re.I)
EXCLUDED_PAYLOAD_EXT=(".apk",".dex",".jar",".class",".db",".sqlite",".sqlite3")
def verify_work_payload(entries,role):
    for name in entries:
        if re.fullmatch(r"classes[0-9]*\.dex",name):
            continue
        if name.lower().endswith(EXCLUDED_PAYLOAD_EXT):
            raise ValueError("Unexpected embedded executable or database: "+role)
        if name.startswith(("assets/","res/raw/")) and EXCLUDED_PRIVATE_ASSET.search(name):
            raise ValueError("Demo or synthetic asset in ordinary APK: "+role)

def verify_work_dex(content,role):
    if any(s in content for s in EXCLUDED_RESEARCH_DEX) or EXCLUDED_TIMELINE_DEX.search(content):
        raise ValueError("Research or test namespace present in ordinary APK: "+role)


def no_duplicates(items):
    out={}
    for key,value in items:
        if key in out:raise ValueError("Duplicate JSON key")
        out[key]=value
    return out


def config(path):
    data=json.loads(path.read_text(),object_pairs_hook=no_duplicates)
    if not isinstance(data,dict) or set(data)!={"purpose","declaredSourceCommit","components"}:
        raise ValueError("Invalid expected set schema")
    if data["purpose"] not in ("qa-local","owner-approved-pins"):
        raise ValueError("Expected explicit certificate purpose")
    if not isinstance(data["declaredSourceCommit"],str) or not HEX40.fullmatch(data["declaredSourceCommit"]):
        raise ValueError("Full declared commit required")
    requested=data["components"]
    if not isinstance(requested,dict) or set(requested)!=set(ROLES):
        raise ValueError("Exactly CORE, M01, M02 and M03 required")
    pins=[]
    for role,item in requested.items():
        if (not isinstance(item,dict) or set(item)!={"versionCode","certificateSha256"}
                or type(item["versionCode"]) is not int or not 1<=item["versionCode"]<=999_999_999
                or not isinstance(item["certificateSha256"],str) or not gate.SHA.fullmatch(item["certificateSha256"])):
            raise ValueError("Invalid version or exact expected certificate for "+role)
        pins.append(item["certificateSha256"])
    if len(set(pins))!=len(pins):
        raise ValueError("Component signing certificates must be distinct")
    return data



WORK_ROOT="org.glukopapa.v4.lite."
FUNCTIONAL_MARKER=WORK_ROOT+"functionalLedgerV2"
RECOVERY_MARKER=WORK_ROOT+"protectedFirstRestoreTest"
ATTEMPT_MARKER=WORK_ROOT+"internalAttemptV2"
ATTEMPT_PROVIDER=WORK_ROOT+"working.WorkBoundAttemptProvider"
ATTEMPT_AUTHORITY=WORK_ROOT+"core.attempts"
RECOVERY_ACTIVITY=WORK_ROOT+"working.WorkFunctionalBoundRestoreHost"
PERSONAL_CORE_MARKER=WORK_ROOT+"personalRecoveryCoreV1"
PERSONAL_ENTRY_MARKER=WORK_ROOT+"personalRecoveryEntryV1"
PERSONAL_CORE_PROVIDER=WORK_ROOT+"working.PersonalRecoveryAttemptProvider"
PERSONAL_ENTRY_PROVIDER=WORK_ROOT+"working.PersonalRecoveryEntryProvider"
PERSONAL_ACTIVITY=WORK_ROOT+"working.PersonalRecoveryRestoreActivity"
PERSONAL_ROLES=("core","m02","m03")
PERSONAL_CORE_CLASSES={"PersonalRecoveryAttemptProvider","PersonalRecoveryPair","PersonalRecoveryRestoreActivity",
                       "PersonalRecoveryPeerContract","WorkingV2FilesActivity","WorkingCorrectionRestore","ProtectedOriginalFile",
                       "WorkBoundRecordingPort"}
PERSONAL_ENTRY_CLASSES={"PersonalRecoveryEntryProvider","PersonalRecoveryPeerContract","WorkBoundRecordingClient"}

def personal_provider(role):
    return ((PERSONAL_CORE_PROVIDER,ATTEMPT_AUTHORITY) if role=="core" else
            (PERSONAL_ENTRY_PROVIDER,WORK_ROOT+role+".recovery"))

RECOVERY_CORE_CLASSES={"WorkBoundAttemptProvider","WorkingV2FilesActivity","WorkingCorrectionRestore",
                       "WorkFunctionalBoundRestoreHost","ProtectedOriginalFile"}
EXPLICIT_MEAL_PICKER=WORK_ROOT+"working.WorkMealLinkPickerActivity"
EXPLICIT_JOURNAL_DETAIL=WORK_ROOT+"working.WorkJournalLinkActivity"
FUNCTIONAL_EXPLICIT=(EXPLICIT_MEAL_PICKER,EXPLICIT_JOURNAL_DETAIL)
FUNCTIONAL_PRIVATE=tuple(WORK_ROOT+"working."+name for name in (
    "WorkModuleStatusActivity","WorkSourceStatusActivity","WorkJournalDetailsActivity",
    "WorkCoreV2DetailsActivity","WorkFunctionalExportActivity","WorkReadOnlyModuleCheck"))
READ_ONLY_MODULE_CHECK=WORK_ROOT+"working.WorkReadOnlyModuleCheck"
FORBIDDEN_FUNCTIONAL_CLASSES=("BoundFactClient","WorkBoundAttemptProvider","WorkCoreV2FilesActivity",
    "WorkingV2FilesActivity","WorkingCorrectionRestore","WorkFunctionalBoundRestoreHost","WorkBackupActivity","WorkingLedgerRestore",
    "WorkingLedgerBackup","ProtectedOriginalFile","WorkModuleInspectionActivity","WorkModuleInstallResult",
    "WorkModuleArchive")
FORBIDDEN_FUNCTIONAL_DEX=tuple(b"/"+name.encode()+sep
    for name in FORBIDDEN_FUNCTIONAL_CLASSES for sep in (b";",b"$"))
REQUIRED_FUNCTIONAL_CORE_DEX={b"/WorkCoreV2DetailsActivity;",b"/WorkFunctionalExportActivity;",
    b"/WorkMealLinkPickerActivity;",b"/WorkJournalLinkActivity;",
    b"/WorkInstalledModule;",b"/WorkReadOnlyModuleCheck;",b"/WorkArchiveFileReview;"}
WORK_ACTIVITY={role: WORK_ROOT+name for role,name in {
    "core":"working.WorkCoreActivity", "m01":"m01.WorkJournalActivity",
    "m02":"working.WorkMealEntryActivity","m03":"working.WorkInjectionEntryActivity"}.items()}
WORK_PROVIDERS={WORK_ROOT+"working."+klass:WORK_ROOT+"core."+suffix for klass,suffix in (
    ("WorkJournalProvider","journal"),("WorkFactStageProvider","offer"),("WorkFactReceiptProvider","receipts"))}
ELEMENT=re.compile(r"^( +)E: ([\w-]+) \(line=\d+\)$")
ATTR=re.compile(r"^ +A: http://schemas\.android\.com/apk/res/android:([A-Za-z]+)\(0x[0-9a-f]+\)=(.*)$")
COMPONENTS={"activity","activity-alias","provider","receiver","service"}


def manifest_nodes(xml,*,track_unknown_attrs=False):
    stack=[]
    root=[]
    for line in xml.splitlines():
        element=ELEMENT.fullmatch(line)
        if element:
            indent=len(element[1])
            while stack and stack[-1][0]>=indent:stack.pop()
            node=(element[2],{},[])
            (stack[-1][1][2] if stack else root).append(node)
            stack.append((indent,node))
        elif line.lstrip().startswith("E:"):
            raise ValueError("Unrecognized Android manifest element")
        elif (attr:=ATTR.fullmatch(line)):
            if not stack or attr[1] in stack[-1][1][1]:
                raise ValueError("Duplicate Android manifest attribute")
            value=attr[2]
            if value.startswith('"'):
                value=value.partition(' (Raw: ')[0]
                if not value.endswith('"'):raise ValueError("Invalid Android manifest value")
                value=value[1:-1]
            stack[-1][1][1][attr[1]]=value
        elif track_unknown_attrs and stack and line.lstrip().startswith("A:"):
            stack[-1][1][1]["#unrecognized"]=True
    if len(root)!=1 or root[0][0]!="manifest":
        raise ValueError("Invalid Android manifest root")
    return root[0][2]


def verify_functional_manifest(root,app,role,protected_recovery_test=False,personal_recovery=False):
    metadata=[attrs for tag,attrs,_ in app if tag=="meta-data"]
    expected_meta=[{"name":FUNCTIONAL_MARKER,"value":"true"}] if role=="core" else [
        {"name":WORK_ROOT+"work.module","value":role},
        {"name":WORK_ROOT+"work.apiMin","value":"1"},
        {"name":WORK_ROOT+"work.apiMax","value":"1"}]
    if protected_recovery_test:
        if role=="core":expected_meta.append({"name":RECOVERY_MARKER,"value":"true"})
        elif role in ("m02","m03"):
            expected_meta.append({"name":ATTEMPT_MARKER,"value":"true"})
    if personal_recovery and role in PERSONAL_ROLES:
        expected_meta.append({"name":PERSONAL_CORE_MARKER if role=="core" else PERSONAL_ENTRY_MARKER,"value":"true"})
    if (protected_recovery_test or personal_recovery) and role in ("m02","m03"):
        queries=[node for tag,_,nodes in root if tag=="queries" for node in nodes if node[0]=="provider"]
        expected_queries=[("provider",{"authorities":WORK_ROOT+"core."+port},[])
                          for port in ("offer","receipts","attempts")]
        if len(queries)!=len(expected_queries) or any(q not in queries for q in expected_queries):
            raise ValueError("Unexpected bound module provider visibility for "+role)
    if (sorted(metadata,key=lambda item:item.get("name",""))!=sorted(expected_meta,key=lambda item:item["name"])
        or any(attrs.get("name")==FUNCTIONAL_MARKER for _,attrs,_ in root)):
        raise ValueError("Unexpected fresh-install profile marker for "+role)
    components={(tag,attrs.get("name"),attrs.get("exported")) for tag,attrs,_ in app if tag in COMPONENTS}
    expected={("activity",WORK_ACTIVITY[role],"true")}
    if role=="core":
        expected.update(("provider",name,"true") for name in WORK_PROVIDERS)
        expected.update(("activity",name,"false") for name in FUNCTIONAL_PRIVATE)
        expected.update(("activity",name,"true") for name in FUNCTIONAL_EXPLICIT)
    elif role=="m02":
        expected.add(("activity",WORK_ROOT+"working.MealPlanActivity","false"))
    if protected_recovery_test and role=="core":
        expected.add(("provider",ATTEMPT_PROVIDER,"true"))
        expected.add(("activity",RECOVERY_ACTIVITY,"false"))
        restore=[node for node in app if node[1].get("name")==RECOVERY_ACTIVITY]
        if restore!=[("activity",{"name":RECOVERY_ACTIVITY,"exported":"false"},[])]:
            raise ValueError("Unexpected route on private first restore")
    if personal_recovery and role in PERSONAL_ROLES:
        name,authority=personal_provider(role)
        expected.add(("provider",name,"true"))
        nodes=[node for node in app if node[1].get("name")==name]
        if nodes!=[("provider",{"name":name,"exported":"true","authorities":authority,"grantUriPermissions":"false"},[])]:
            raise ValueError("Unexpected personal recovery provider for "+role)
        if role=="core":
            expected.add(("activity",PERSONAL_ACTIVITY,"false"))
            if [node for node in app if node[1].get("name")==PERSONAL_ACTIVITY]!=[
                    ("activity",{"name":PERSONAL_ACTIVITY,"exported":"false"},[])]:
                raise ValueError("Unexpected route on personal first restore")
    if components!=expected:
        raise ValueError("Unexpected fresh-install component surface for "+role)
    if role=="core":
        helper=[(tag,attrs,children) for tag,attrs,children in app if attrs.get("name")==READ_ONLY_MODULE_CHECK]
        if helper!=[("activity",{"name":READ_ONLY_MODULE_CHECK,"exported":"false"},[])]:
            raise ValueError("Unexpected route on private module inspection")


def work_network_manifest(root,role):
    permissions=[(tag,attrs,children) for tag,attrs,children in root if tag.startswith("uses-permission")]
    app_attrs=[attrs for tag,attrs,_ in root if tag=="application"]
    if len(app_attrs)!=1:
        raise ValueError("Expected one Android application")
    config=app_attrs[0].get("networkSecurityConfig")
    if not permissions:
        if config is not None:raise ValueError("Unexpected Android network configuration: "+role)
        return None
    if role!="core" or permissions!=[("uses-permission",{"name":"android.permission.INTERNET"},[])]:
        raise ValueError("Unexpected Android permission in ordinary APK: "+role)
    if (not isinstance(config,str) or not re.fullmatch(r"@0x[0-9a-fA-F]{8}",config)
            or app_attrs[0].get("usesCleartextTraffic") not in (None,"false")):
        raise ValueError("CORE Internet permission lacks constrained cleartext policy")
    return config[1:]


def verify_local_network_resource(network_id,resources,xml):
    blocks=re.split(r"(?m)(?=^\s*resource 0x)",resources)
    headers=[block for block in blocks if re.match(
        r"\s*resource "+re.escape(network_id)+r" (?:[\w.]+:)?xml/local_xdrip_network\b",block,re.I)]
    if len(headers)!=1:
        raise ValueError("CORE network policy resource does not match manifest")
    options=re.findall(r"(?m)^\s*\([^\n]*",headers[0])
    if len(options)!=1 or not re.fullmatch(r"\s*\(\) \(file\) res/xml/local_xdrip_network\.xml(?: type=XML)?\s*",options[0],re.I):
        raise ValueError("Unexpected CORE network policy variant")
    lines=[re.sub(r" \(line=\d+\)$","",x.strip()).partition(" (Raw: ")[0]
           for x in xml.splitlines() if x.strip()]
    prefix=['E: network-security-config','E: base-config','A: cleartextTrafficPermitted=false',
            'E: domain-config','A: cleartextTrafficPermitted=true','E: domain','A: includeSubdomains=false']
    loopback={'T: "127.0.0.1"', "T: '127.0.0.1'"}
    if len(lines)!=8 or lines[:7]!=prefix or lines[7] not in loopback:
        raise ValueError("CORE cleartext XML is not the reviewed base-deny / numeric-loopback rule")


def verify_surface(xml,role,*,functional_v2_fresh_install=False,protected_recovery_test=False,personal_recovery=False):
    if personal_recovery and protected_recovery_test:raise ValueError("Conflicting recovery modes")
    functional_v2_fresh_install=functional_v2_fresh_install or personal_recovery
    root=manifest_nodes(xml,track_unknown_attrs=functional_v2_fresh_install)
    network=work_network_manifest(root,role)
    apps=[children for tag,_,children in root if tag=="application"]
    if len(apps)!=1:raise ValueError("Expected one Android application")
    if functional_v2_fresh_install:verify_functional_manifest(root,apps[0],role,protected_recovery_test,personal_recovery)
    expected={WORK_ACTIVITY[role]:("activity",None)}
    if role=="core":
        expected.update({n:("provider",a) for n,a in WORK_PROVIDERS.items()})
        if functional_v2_fresh_install:expected.update((name,("activity",None)) for name in FUNCTIONAL_EXPLICIT)
        if protected_recovery_test:expected[ATTEMPT_PROVIDER]=("provider",ATTEMPT_AUTHORITY)
    if personal_recovery and role in PERSONAL_ROLES:
        name,authority=personal_provider(role)
        expected[name]=("provider",authority)
    seen=set()
    exposed={}
    for tag,attrs,children in apps[0]:
        if tag=="meta-data":continue
        if tag not in COMPONENTS:raise ValueError("Unreviewed Android application element: "+tag)
        name=attrs.get("name")
        if not name or name in seen or attrs.get("exported") not in ("true","false"):
            raise ValueError("Android component must have unique name and explicit export policy")
        seen.add(name)
        if tag=="provider":
            if attrs.get("grantUriPermissions")!="false" or children:
                raise ValueError("Provider URI sharing or extra routing is forbidden")
        if attrs["exported"]=="false":continue
        exposed[name]=(tag,attrs.get("authorities"))
        if functional_v2_fresh_install and role=="core" and name in FUNCTIONAL_EXPLICIT:
            if tag!="activity" or attrs!={"name":name,"exported":"true"} or children:
                raise ValueError("Unexpected explicit functional manifest route")
        if protected_recovery_test and name==ATTEMPT_PROVIDER:
            if attrs!={"name":ATTEMPT_PROVIDER,"exported":"true","grantUriPermissions":"false","authorities":ATTEMPT_AUTHORITY}:
                raise ValueError("Unexpected protected IPC provider attributes")
        if name==WORK_ACTIVITY[role]:
            launcher=[("action",{"name":"android.intent.action.MAIN"},[]),
                      ("category",{"name":"android.intent.category.LAUNCHER"},[])]
            if (len(children)!=1 or children[0][0:2]!=("intent-filter",{}) or
                    len(children[0][2])!=2 or any(x not in children[0][2] for x in launcher)):
                raise ValueError("Unexpected exported launcher route: "+role)
    if exposed!=expected:
        raise ValueError("Unexpected externally accessible Android component: "+role)
    return network


def inspect(path,expected,tools,*,functional_v2_fresh_install=False,protected_recovery_test=False,personal_recovery=False):
    if personal_recovery and protected_recovery_test:raise ValueError("Conflicting recovery modes")
    functional_v2_fresh_install=functional_v2_fresh_install or protected_recovery_test or personal_recovery
    if functional_v2_fresh_install and expected["purpose"]!="owner-approved-pins":
        raise ValueError("Explicit fresh-install verification requires the approved owner pins")
    inventory=[]
    files=set(x.name for x in path.iterdir() if x.suffix.lower()==".apk")
    if files!={r+".apk" for r in ROLES}:
        raise ValueError("Unexpected APK set")
    observed={}
    for role in ROLES:
        apk=path/(role+".apk")
        if apk.is_symlink() or not apk.is_file():raise ValueError("Invalid APK path")
        qa_core=protected_recovery_test and role=="core"
        observed[role]=gate.check(apk,role,expected["components"][role]["certificateSha256"],tools,
                                  functional_bound_qa=qa_core,functional_bound_restore_qa=qa_core,
                                  personal_recovery=personal_recovery and role in PERSONAL_ROLES)
    for role in ROLES:
        apk=path/(role+".apk")
        item=expected["components"][role]
        sha=observed[role]
        m=gate.cmd(tools/"aapt2","dump","badging",apk)
        fields=re.findall(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'",m,re.M)
        if len(fields)!=1 or fields[0][:2]!=(gate.PACKAGE[role],str(item["versionCode"])):
            raise ValueError("Unexpected installed identity/version: "+role)
        xml=gate.cmd(tools/"aapt2","dump","xmltree","--file","AndroidManifest.xml",apk)
        markers={WORK_ROOT+"internalLedgerV2",WORK_ROOT+"internalBoundV1",ATTEMPT_MARKER,ATTEMPT_AUTHORITY,RECOVERY_MARKER,PERSONAL_CORE_MARKER,PERSONAL_ENTRY_MARKER}
        allowed=({ATTEMPT_AUTHORITY,RECOVERY_MARKER} if role=="core" else
                 {ATTEMPT_AUTHORITY,ATTEMPT_MARKER} if role in ("m02","m03") else set()) if protected_recovery_test else set()
        if personal_recovery and role in PERSONAL_ROLES:
            allowed={ATTEMPT_AUTHORITY,PERSONAL_CORE_MARKER if role=="core" else PERSONAL_ENTRY_MARKER}
        detected={marker for marker in markers if marker in xml}
        if detected!=allowed:
            if not protected_recovery_test:
                raise ValueError("Isolated ledger or attempt path cannot enter an ordinary APK set")
            raise ValueError("Protected recovery manifest mode mismatch: "+role)
        if (protected_recovery_test or personal_recovery) and role in PERSONAL_ROLES and item["versionCode"]<2:
            raise ValueError("Recovery requires CORE and both recording modules at versionCode >= 2")
        if "android.permission.REQUEST_INSTALL_PACKAGES" in xml:
            raise ValueError("Installer probe permission present")
        network=verify_surface(xml,role,functional_v2_fresh_install=functional_v2_fresh_install,
                               protected_recovery_test=protected_recovery_test,personal_recovery=personal_recovery)
        if network is not None:
            resources=gate.cmd(tools/"aapt2","dump","resources",apk)
            cleartext=gate.cmd(tools/"aapt2","dump","xmltree","--file","res/xml/local_xdrip_network.xml",apk)
            verify_local_network_resource(network,resources,cleartext)
        required=REQUIRED_FUNCTIONAL_CORE_DEX.copy() if functional_v2_fresh_install and role=="core" else set()
        allowed_classes=(RECOVERY_CORE_CLASSES if role=="core" else
                         {"BoundFactClient"} if role in ("m02","m03") else set()) if protected_recovery_test else set()
        if personal_recovery and role in PERSONAL_ROLES:
            allowed_classes=PERSONAL_CORE_CLASSES if role=="core" else PERSONAL_ENTRY_CLASSES
        required|={b"/"+name.encode()+b";" for name in allowed_classes}
        forbidden=tuple(item for item in FORBIDDEN_FUNCTIONAL_DEX if item[1:-1].decode("ascii") not in allowed_classes)
        peers=tuple(r for r in ROLES if r!="core") if role=="core" else ("core",)
        pinned={expected["components"][r]["certificateSha256"].encode() for r in peers}
        with zipfile.ZipFile(apk) as z:
            verify_work_payload(z.namelist(),role)
            for name in z.namelist():
                if not re.fullmatch(r"classes[0-9]*\.dex",name):continue
                content=z.read(name)
                verify_work_dex(content,role)
                if role=="core" and any(s in content for s in QA_UI):
                    raise ValueError("Validation-only route present")
                if functional_v2_fresh_install:
                    blocked=next((item for item in forbidden if item in content),None)
                    if blocked is not None:
                        raise ValueError("Isolated trial or legacy code in fresh-install APK: "+role+" ("+blocked[1:-1].decode("ascii")+")")
                    required={entry for entry in required if entry not in content}
                pinned={p for p in pinned if p not in content}
        if required:raise ValueError("Required fresh-install routes unavailable in "+role+" DEX")
        if pinned:raise ValueError("Expected peer certificate not present in "+role)
        # The exact bytes are verified a second time after metadata inspection.
        with apk.open("rb") as f:
            if hashlib.file_digest(f,"sha256").hexdigest()!=sha:raise ValueError("APK changed during verification")
        inventory.append({"role":role,"packageName":fields[0][0],"file":apk.name,
            "versionCode":item["versionCode"],"versionName":fields[0][2],
            "certificateSha256":item["certificateSha256"],"sha256":sha,"bytes":apk.stat().st_size})
    scope=("protected-recovery-emulator-only" if protected_recovery_test else
           "personal-recovery-package-identity" if personal_recovery else "technical-identity-only")
    return {"schema":"glucopapa-v4-lite-apk-inventory-v1","scope":scope,
        "purpose":expected["purpose"],"declaredSourceCommit":expected["declaredSourceCommit"],"apk":inventory}


def main():
    p=argparse.ArgumentParser()
    p.add_argument("mode",choices=("record","verify"))
    p.add_argument("--expected",type=pathlib.Path,required=True)
    p.add_argument("--apks",type=pathlib.Path,required=True)
    p.add_argument("--build-tools",type=pathlib.Path,required=True)
    p.add_argument("--inventory",type=pathlib.Path,required=True)
    profile=p.add_mutually_exclusive_group()
    profile.add_argument("--functional-v2-fresh-install",action="store_true",
        help="Explicitly verify the clean Android 16 owner profile; not update authorization")
    profile.add_argument("--protected-recovery-test",action="store_true",
        help="Verify an explicitly assembled protected Android 16 emulator-only recovery set")
    profile.add_argument("--personal-recovery",action="store_true",
        help="Verify the exact private first-empty recovery package, not runtime acceptance")
    a=p.parse_args()
    try:
        observed=inspect(a.apks,config(a.expected),a.build_tools,
            functional_v2_fresh_install=a.functional_v2_fresh_install,protected_recovery_test=a.protected_recovery_test,
            personal_recovery=a.personal_recovery)
        if a.mode=="record":
            with a.inventory.open("x",encoding="utf-8") as f:
                f.write(json.dumps(observed,sort_keys=True,indent=2)+"\n")
        elif json.loads(a.inventory.read_text(),object_pairs_hook=no_duplicates)!=observed:
            raise ValueError("Inventory does not match exact APK bytes")
        print("PASS "+observed["purpose"]+": exact identities and hashes of four technical APKs")
    except (ValueError,OSError,gate.subprocess.SubprocessError,zipfile.BadZipFile) as e:
        print("REJECTED: "+str(e),file=sys.stderr);return 1
    return 0


if __name__=="__main__":
    sys.exit(main())
