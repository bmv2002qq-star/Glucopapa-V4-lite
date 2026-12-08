"""Check ordinary WORK V1 against the shipped manifest and receiver method names."""
import json
import re
from pathlib import Path
import xml.etree.ElementTree as ET

from jsonschema import Draft202012Validator

ROOT = Path(__file__).resolve().parents[2]
SCHEMA = json.loads((ROOT / "docs/api-v1.schema.json").read_text())
A = "{http://schemas.android.com/apk/res/android}"
CORE = ROOT / "core/working"
PKG = "org.glukopapa.v4.lite"
PORTS = {
    "journal": {
        "readPage.v1": ("M01", "READ_PAGE", "ALL_WORK"),
        "readPageWithNutrition.v1": ("M01", "READ_PAGE", "ALL_WORK"),
        "checkSnapshot.v1": ("M01", "READ_PAGE", "FUNCTIONAL_WORK"),
    },
    "offer": {
        "offerMeal.v1": ("M02", "SUBMIT_MEAL_FACT", "ALL_WORK"),
        "offerInjection.v1": ("M03", "SUBMIT_INJECTION_FACT", "ALL_WORK"),
    },
    "receipts": {"lookup.v1": ("M02", "LOOKUP_RECEIPT", "ALL_WORK")},
}
paths = {
    "journal": ("java", "WorkingJournalContentPort.java"),
    "offer": ("java", "WorkingFactProposalProvider.java"),
    "receipts": ("app", "WorkFactReceiptProvider.java"),
}
row_validator = Draft202012Validator(dict(SCHEMA, **{"$ref": "#/$defs/WorkV1Port"}))
registry_validator = Draft202012Validator(dict(SCHEMA, **{"$ref": "#/$defs/WorkV1Registry"}))
root = ET.parse(CORE / "AndroidManifest.xml")
providers = root.findall("./application/provider")
assert len(providers) == 3
assert {e.attrib[A+"authorities"] for e in providers} == {f"{PKG}.core.{name}" for name in PORTS}
assert all(e.attrib[A+"exported"] == "true" and e.attrib[A+"grantUriPermissions"] == "false" for e in providers)
rows = []
for suffix, entries in PORTS.items():
    tree, leaf = paths[suffix]
    source = (CORE / tree / "org/glukopapa/v4/lite/working" / leaf).read_text()
    assert set(re.findall(r'"([A-Za-z]+\.v1)"\.equals\(method\)', source)) == set(entries)
    for method, (module, cap, availability) in entries.items():
        rows.append(dict(domain="WORK", apiMajor=1, moduleId=module, authority=f"{PKG}.core.{suffix}",
                         method=method, capability=cap, availability=availability))
rows.append(dict(rows[-1], moduleId="M03"))
for row in rows:
    row_validator.validate(row)
    for key, value in (("domain", "TEST"), ("apiMajor", 2), ("moduleId", "M06"),
                       ("method", "restore.v1"), ("capability", "PUBLISH_MODEL_RESULT"),
                       ("authority", PKG + ".core.trial")):
        assert not row_validator.is_valid(dict(row, **{key: value})), key
    assert not row_validator.is_valid(dict(row, trusted=True))
assert not row_validator.is_valid(dict(rows[2], availability="ALL_WORK"))
for row in rows[:3]:
    assert not row_validator.is_valid(dict(row, moduleId="M02"))
assert not row_validator.is_valid(dict(rows[3], moduleId="M03"))
assert not row_validator.is_valid(dict(rows[4], moduleId="M02"))

registry_caps = {
    "M01": ["READ_PAGE"],
    "M02": ["SUBMIT_MEAL_FACT", "LOOKUP_RECEIPT"],
    "M03": ["SUBMIT_INJECTION_FACT", "LOOKUP_RECEIPT"],
}
for role, caps in registry_caps.items():
    known = dict(moduleId=role, packageName=f"{PKG}.{role.lower()}", signingCertSha256="1"*64,
                 apiMin=1, apiMax=1, domain="WORK", enabled=True, profile="local-owner", capabilities=caps)
    registry_validator.validate(known)
    registry_validator.validate(dict(known, capabilities=caps[::-1]))
    for key, value in (("packageName", f"{PKG}.m06"), ("domain", "RESEARCH"), ("enabled", False),
                       ("signingCertSha256", "invalid"), ("profile", "other"), ("apiMax", 2),
                       ("capabilities", caps + ["READ_SNAPSHOT"]), ("capabilities", [])):
        assert not registry_validator.is_valid(dict(known, **{key: value})), key

assert SCHEMA["$defs"]["MealLine"]["properties"]["portionUnit"]["enum"] == ["g", "ml"]
assert "amountUnits" in SCHEMA["$defs"]["InjectionPayload"]["required"]
assert SCHEMA["$defs"]["CgmPayload"]["properties"]["rawUnit"]["enum"] == ["mmol/L", "mg/dL", "UNKNOWN"]
print("PASS 7 shipped WORK route/role pairs, three registry roles and explicit units")
