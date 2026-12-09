"""Match the functional M01 contract to the shipped reader and the non-writing CORE route."""
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path
from jsonschema import Draft202012Validator
from test_schema import CHECKER

ROOT=Path(__file__).resolve().parents[2]
schema=json.loads((ROOT/"docs/work-m01.schema.json").read_text())
Draft202012Validator.check_schema(schema)
def validator(name):
    return Draft202012Validator(dict(schema, **{"$ref":"#/$defs/"+name}), format_checker=CHECKER)

core="core/working/"
package="org/glukopapa/v4/lite/working/"
def source(path):
    return (ROOT/path).read_text()
port=source(core+"java/"+package+"WorkingJournalContentPort.java")
client=source("modules/m01/working/android/org/glukopapa/v4/lite/m01/WorkingJournalClient.java")
gate=source(core+"functional/"+package+"WorkJournalLinkActivity.java")
binding=source(core+"app/"+package+"WorkingJournalLinkGrant.java")
payload=source(core+"java/"+package+"WorkingJournalPort.java")
builder=source("tools/build-work-pair.sh")
manifest=ET.fromstring(source(core+"AndroidManifest.xml"))
ns="{http://schemas.android.com/apk/res/android}"

assert set(re.findall(r'"([a-zA-Z]+\.v1)"\.equals\(method\)',port))=={"readPage.v1","readPageWithNutrition.v1","checkSnapshot.v1"}
assert all("throw unsupported()" in line for line in port.splitlines() if re.search(r'\b(query|insert|update|delete)\(Uri',line))
assert set(re.findall(r'extras\.get(?:Int|String|Boolean)\("([^"]+)"',port))==set().union(
    *(definition["properties"] for key,definition in schema["$defs"].items() if key.endswith("Query")))
assert 'extras.containsKey("cursor")' in port and 'putString("code","BAD_QUERY")' in port
assert all(token in payload and token in client for token in ("[0-9a-f]{48}","[0-9a-f]{64}"))
assert all(item in client for item in ("ids.length!=stamps.length","ids.length!=kinds.length","amended.length!=ids.length","at.isBefore(to)"))
link=schema["$defs"]["OpenCorrectionEntry"]["properties"]
assert link["action"]["const"] in gate and link["action"]["const"] in client
assert link["component"]["const"]+'" android:exported="true"' in builder
assert not any(element.attrib[ns+"name"]==link["component"]["const"] for element in manifest.findall("./application/activity"))
assert 'WorkingJournalLinkGrant.FACT' in gate and 'FACT="journalFactId"' in binding and '"journalFactId",factId' in client
assert all(item in gate for item in ("setResult(RESULT_CANCELED)","getLaunchedFromUid()","getCallingActivity()","getClipData()!=null","WorkingJournalLinkGrant.stillAllowed"))
assert all(item in binding for item in ("owner.grant()!=request.grant()","installedMatches","uidPackages.length==1"))
assert 'WorkJournalDetailsActivity" android:exported="false"' in source(core+"AndroidManifest.xml")
assert 'WorkCoreV2DetailsActivity" android:exported="false"' in builder

q={"api":1,"profile":"local-owner","from":"2026-01-01T00:00:00Z","to":"2026-01-02T00:00:00Z","limit":50}
token="a"*48
for name in ("PageQuery","NutritionQuery"):
    v=validator(name)
    v.validate(q)
    v.validate(q|{"wantChangeTag":True,"rowAmendment":True})
    for change in ({"profile":"other"},{"api":2},{"limit":0},{"limit":51},{"from":"2026-02-31T00:00:00Z"},{"dose":3}):
        assert not v.is_valid(q|change),change
validator("PageQuery").validate(q|{"cursor":token})
assert not validator("NutritionQuery").is_valid(q|{"cursor":token})
validator("SnapshotQuery").validate({"api":1,"profile":"local-owner","changeTag":"b"*64})
assert not validator("SnapshotReply").is_valid({"code":"UNCHANGED","ids":["example"]})

page={"code":"OK","ids":[],"occurred":[],"kind":[],"next":token}
validator("PageReply").validate(page)
assert not validator("PageReply").is_valid(page|{"code":"DENIED"})
assert not validator("PageReply").is_valid(page|{"ids":["same","same"]})
assert not validator("PageReply").is_valid(page|{"kind":["CGM"]})
validator("PageReply").validate({"code":"DENIED"})
result={"tooMany":False,"meals":1,"totals":[None,"0",None,None],"missing":[1,0,1,1]}
validator("NutritionReply").validate(page|{"nutrition":result})
assert not validator("NutritionReply").is_valid(page|{"nutrition":result|{"tooMany":True}})

open_row={"domain":"FUNCTIONAL_WORK","caller":link["caller"]["const"],"component":link["component"]["const"],
          "action":link["action"]["const"],"data":None,"clipData":None,
          "extras":{"journalFactId":"01234567-abcd-0123-abcd-0123456789ab"}}
v=validator("OpenCorrectionEntry")
v.validate(open_row)
for change in ({"domain":"TEST"},{"caller":"org.glukopapa.v4.lite.m02.WorkMealEntryActivity"},{"data":"content://other"},
               {"extras":{"journalFactId":"nearest"}},{"extras":open_row["extras"]|{"amount":4}},
               {"extras":open_row["extras"]|{"grant":1}}):
    assert not v.is_valid(open_row|change),change
print("PASS M01 WORK canonical page, nutrition, snapshot and explicit CORE review boundary")
