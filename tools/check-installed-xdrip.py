#!/usr/bin/env python3
"""Read-only comparison of xDrip installation against an independently trusted APK."""
import argparse
import hashlib
import json
import pathlib
import re
import subprocess
import sys
import tempfile

PACKAGE="com.eveningoutpost.dexdrip"
AUTHORITY=PACKAGE+".contentprovider"
SERIAL=re.compile(r"[A-Za-z0-9_.:\-]{1,128}")
BASE=re.compile(r"/data/app/[A-Za-z0-9_=~.+/\-]+/base\.apk")
USER_ID=re.compile(r"(?:0|[1-9][0-9]{0,8})")
APK_BYTES=re.compile(r"[1-9][0-9]{0,8}")
MAX_APK_BYTES=256*1024*1024
VERSION_NAME=re.compile(r"[A-Za-z0-9][A-Za-z0-9._+-]{0,79}")
DIGEST=re.compile(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-f]{64})$",re.M)


def parse_base(raw):
    paths=[line.strip().removeprefix("package:") for line in raw.splitlines() if line.strip()]
    if (len(paths)!=1 or not BASE.fullmatch(paths[0]) or any(part in ("..",".") for part in paths[0].split("/"))
        or any(not line.strip().startswith("package:") for line in raw.splitlines() if line.strip())):
        raise ValueError("No single supported installed base APK; split or unexpected installations are not supported")
    return paths[0]


def identity_with_manifest(badging,manifest,signatures):
    ids=re.findall(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'",badging,re.M)
    certs=DIGEST.findall(signatures)
    if len(ids)!=1 or ids[0][0]!=PACKAGE or not 1<=int(ids[0][1])<=9_007_199_254_740_991 or not VERSION_NAME.fullmatch(ids[0][2]):
        raise ValueError("Unexpected xDrip package or version")
    if len(certs)!=1:
        raise ValueError("Expected one current APK signing certificate")
    return (int(ids[0][1]),certs[0],ids[0][2]),manifest_advisory(manifest)


def parse_identity(badging,manifest,signatures):
    return identity_with_manifest(badging,manifest,signatures)[0]


ELEMENT = re.compile(r"^( *)E: ([A-Za-z_][A-Za-z0-9_.:-]*)(?:\s|$)")
ATTR = re.compile(r"^( *)A: (?:android:|http://schemas\.android\.com/apk/res/android:)([A-Za-z]+)\([^)]*\)=(.*)$")


def manifest_advisory(xml):
    stack = []
    providers = []
    for line in xml.splitlines():
        if node := ELEMENT.match(line):
            indent, tag = len(node[1]), node[2]
            while stack and stack[-1][0] >= indent:
                stack.pop()
            attrs = {}
            if tag == "provider" and stack and stack[-1][1] == "application":
                providers.append((stack[-1][2], attrs))
            stack.append((indent, tag, attrs))
        elif (field := ATTR.match(line)) and stack:
            attrs = stack[-1][2]
            if field[2] in attrs:
                raise ValueError("Duplicate Android manifest attribute")
            attrs[field[2]] = field[3].partition(" (Raw: ")[0]
    matching = [(app, provider) for app, provider in providers if provider.get("authorities") == f'"{AUTHORITY}"']
    if len(matching) != 1:
        raise ValueError("Expected one known xDrip provider inside the application")
    app, provider = matching[0]

    def flag(attrs, name):
        return {"true": True, "false": False}.get(attrs.get(name), None)

    permission = None
    for attrs, name in ((provider, "readPermission"), (provider, "permission"), (app, "permission")):
        if name in attrs:
            value = attrs[name]
            permission = value[1:-1] if re.fullmatch(r'"[A-Za-z0-9_.-]{0,240}"', value) else "UNRESOLVED"
            break
    return {"providerExportedDeclared": flag(provider, "exported"),
            "providerEnabledDeclared": flag(provider, "enabled"),
            "applicationEnabledDeclared": flag(app, "enabled"),
            "declaredReadPermission": permission}


def declared_access(fields):
    if any(fields[k] is False for k in (
        "providerExportedDeclared", "providerEnabledDeclared", "applicationEnabledDeclared"
    )):
        return "BLOCKED_BY_MANIFEST"
    if fields["declaredReadPermission"] == "UNRESOLVED":
        return "UNKNOWN_MANIFEST"
    if fields["declaredReadPermission"]:
        return "CHECK_ANDROID_PERMISSION"
    if fields["providerExportedDeclared"] is not True:
        return "UNKNOWN_MANIFEST"
    return "NO_EXPLICIT_BLOCKER"


def offline(a):
    (version, cert, name), digest, fields = checked_apk(a.trusted_apk, a.build_tools, "36")
    print(json.dumps({"packageName": PACKAGE, "authority": AUTHORITY, "versionCode": version, "versionName": name,
        "signerSha256": cert, "apkSha256": digest, "verification": "OFFLINE_APK_MANIFEST_ONLY",
        "deviceVerified": False, "runtimeReadChecked": False,
        "manifestAccess": declared_access(fields), **fields}, sort_keys=True, indent=2))

def compare(trusted,installed):
    if trusted!=installed:
        raise ValueError("Installed xDrip version or signing certificate differs from the trusted APK")


def invocation(*cmd,timeout=30):
    p=subprocess.run(list(map(str,cmd)),capture_output=True,text=True,timeout=timeout,check=False)
    if p.returncode:
        raise ValueError("Local Android tool could not complete the requested read")
    return p.stdout.strip()


def read_apk_with_manifest(apk,tools,sdk):
    if not apk.is_file() or apk.stat().st_size>MAX_APK_BYTES:
        raise ValueError("APK missing or exceeds limit")
    aapt=tools/("aapt2.exe" if sys.platform=="win32" else "aapt2")
    signer=tools/("apksigner.bat" if sys.platform=="win32" else "apksigner")
    manifest=invocation(aapt,"dump","xmltree","--file","AndroidManifest.xml",apk)
    return identity_with_manifest(invocation(aapt,"dump","badging",apk),manifest,
        invocation(signer,"verify","--min-sdk-version",sdk,"--max-sdk-version",sdk,"--print-certs",apk))


def read_apk(apk,tools,sdk):
    identity,_=read_apk_with_manifest(apk,tools,sdk)
    return identity


def file_stamp(apk):
    if apk.is_symlink() or not apk.is_file():
        raise ValueError("Expected a regular, non-symlink APK")
    st=apk.stat()
    if not 1<=st.st_size<=MAX_APK_BYTES:
        raise ValueError("APK size outside limit")
    return st.st_dev,st.st_ino,st.st_size,st.st_mtime_ns,st.st_ctime_ns


def checked_apk(apk,tools,sdk):
    before=file_stamp(apk)
    identity,fields=read_apk_with_manifest(apk,tools,sdk)
    sha=hashlib.sha256()
    remaining=before[2]
    with apk.open("rb") as stream:
        while remaining:
            data=stream.read(min(1024*1024,remaining))
            if not data:
                raise ValueError("APK changed while reading its bytes")
            sha.update(data);remaining-=len(data)
        if stream.read(1):
            raise ValueError("APK changed while reading its bytes")
    if file_stamp(apk)!=before:
        raise ValueError("APK changed while checking its identity")
    return identity,sha.hexdigest(),fields


def current_user(device):
    value=device("shell","am","get-current-user")
    if not USER_ID.fullmatch(value):
        raise ValueError("Active Android user could not be verified")
    return value


def snapshot(device,user):
    base=parse_base(device("shell","pm","path","--user",user,PACKAGE))
    size=device("shell","stat","-c","%s",base)
    if not APK_BYTES.fullmatch(size) or int(size)>MAX_APK_BYTES:
        raise ValueError("Installed xDrip APK size is missing or outside limit")
    return base,int(size)


def run(a):
    if not SERIAL.fullmatch(a.serial) or a.serial.startswith("-"):
        raise ValueError("Explicit attached Android serial required")
    if not a.trusted_apk.is_file():
        raise ValueError("The independently approved xDrip APK is required")
    def device(*cmd,timeout=30):
        return invocation(a.adb,"-s",a.serial,*cmd,timeout=timeout)

    if device("get-state")!="device":
        raise ValueError("Selected Android device is not authorized")
    if (device("shell","getprop","ro.kernel.qemu")=="1" or device("shell","getprop","ro.boot.qemu")=="1"
        or a.serial.startswith("emulator-")):
        raise ValueError("A physical phone is required for this check")
    sdk=device("shell","getprop","ro.build.version.sdk")
    if sdk!="36":
        raise ValueError("This physical validation plan is for Android 16")
    user=current_user(device)
    expected,trusted_digest,_=checked_apk(a.trusted_apk,a.build_tools,sdk)
    if current_user(device)!=user:
        raise ValueError("Active Android user changed while checking")
    base,size=snapshot(device,user)
    with tempfile.TemporaryDirectory(prefix="gp4-xdrip-identity-") as scratch:
        apk=pathlib.Path(scratch)/"installed-base.apk"
        device("pull",base,str(apk),timeout=90)
        if not apk.is_file() or apk.is_symlink() or apk.stat().st_size!=size:
            raise ValueError("Installed xDrip APK copy has an unexpected size")
        installed,installed_digest,fields=checked_apk(apk,a.build_tools,sdk)
    if current_user(device)!=user:
        raise ValueError("Active Android user changed while checking")
    if (base,size)!=snapshot(device,user) or current_user(device)!=user:
        raise ValueError("Installed xDrip changed while checking")
    compare(expected,installed)
    if trusted_digest!=installed_digest:
        raise ValueError("Installed xDrip APK has different bytes from the trusted APK")
    print(json.dumps({"packageName":PACKAGE,"authority":AUTHORITY,"versionCode":installed[0],"versionName":installed[2],
        "signerSha256":installed[1],"androidApi":36,"verification":"INSTALLED_APK_IDENTITY_ONLY",
        "exactApkBytesMatched":True,"runtimeReadChecked":False,
        "manifestAccess":declared_access(fields),**fields},
        sort_keys=True,indent=2))


def main():
    p=argparse.ArgumentParser()
    p.add_argument("--adb",default="adb")
    mode=p.add_mutually_exclusive_group(required=True)
    mode.add_argument("--serial")
    mode.add_argument("--offline-apk",action="store_true",help="Report declared properties without contacting Android")
    p.add_argument("--build-tools",required=True,type=pathlib.Path)
    p.add_argument("--trusted-apk",required=True,type=pathlib.Path)
    a=p.parse_args()
    try:offline(a) if a.offline_apk else run(a)
    except (OSError,ValueError,subprocess.SubprocessError) as e:
        print("REJECTED: "+(str(e) if isinstance(e,ValueError) else "Local tools/device not available"),file=sys.stderr)
        return 1
    return 0


if __name__=="__main__":
    sys.exit(main())
