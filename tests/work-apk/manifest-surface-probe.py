"""Inspect binary manifests built by aapt2. No device or synthetic data in WORK."""
import importlib.util
import pathlib
import subprocess
import sys
import tempfile

sys.dont_write_bytecode=True
root=pathlib.Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location("verify_work",root/"tools/verify-work-set.py")
v=importlib.util.module_from_spec(spec)
spec.loader.exec_module(v)
tools,platform,apks=map(pathlib.Path,sys.argv[1:])
for role in v.ROLES:
    v.verify_surface(v.gate.cmd(tools/"aapt2","dump","xmltree","--file","AndroidManifest.xml",apks/(role+".apk")),role)

base=(root/"core/working/AndroidManifest.xml").read_text()
variants=[
    (base.replace("<queries>", '<uses-permission android:name="android.permission.INTERNET"/><queries>'),"Unexpected Android permission"),
    (base.replace('WorkBackupActivity" android:exported="false"', 'WorkBackupActivity" android:exported="true"'),"Unexpected externally accessible"),
    (base.replace('core.journal"', 'core.other"'),"Unexpected externally accessible"),
    (base.replace('android:grantUriPermissions="false"', 'android:grantUriPermissions="true"'),"URI sharing"),
    (base.replace('<intent-filter>', '<intent-filter><data android:scheme="gp4"/>',1),"Unexpected exported launcher route"),
    (base.replace('WorkBackupActivity" android:exported="false"', 'WorkBackupActivity"'),"explicit export policy"),
]
with tempfile.TemporaryDirectory() as directory:
    d=pathlib.Path(directory)
    for i,(xml,reason) in enumerate(variants):
        manifest=d/"AndroidManifest.xml"
        manifest.write_text(xml)
        apk=d/(str(i)+".apk")
        subprocess.run([tools/"aapt2","link","-I",platform,"--manifest",manifest,"-o",apk],check=True,capture_output=True)
        compiled=v.gate.cmd(tools/"aapt2","dump","xmltree","--file","AndroidManifest.xml",apk)
        try:v.verify_surface(compiled,"core")
        except ValueError as e:assert reason in str(e),(reason,str(e))
        else:raise AssertionError("Invalid APK manifest accepted: "+reason)
print("PASS four real APK manifests; six binary manifest regressions rejected")
