"""Synthetic draft contract tests. No Android or patient data."""
import json
from decimal import Decimal
import math
import re
import unittest
from pathlib import Path
from datetime import datetime
from jsonschema import Draft202012Validator, FormatChecker

SCHEMA = json.loads((Path(__file__).resolve().parents[2] / "docs/api-v1.schema.json").read_text())
STAMP = dict(profileId="synthetic", schemaVersion=1, apiMajor=1, revision=5,
             inputRevision=3, restoreEpoch=0, settingsRevision=1, asOfUtc="2026-01-01T00:00:00Z")
COVER = dict(selectionComplete=True, realHistoryStatus="NOT_PROVEN",
             windowStartUtc="2026-01-01T00:00:00Z", windowEndUtc="2026-01-02T00:00:00Z", reasons=[])

UTC = re.compile(r"([0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2})(?:\.([0-9]{1,9}))?Z")
CHECKER = FormatChecker()

def utc_key(value):
    match = UTC.fullmatch(value)
    if match is None:
        raise ValueError("Invalid canonical UTC")
    return (datetime.fromisoformat(match[1]), int((match[2] or "").ljust(9, "0")))

@CHECKER.checks("date-time", raises=(ValueError, TypeError))
def check_datetime(value):
    if not isinstance(value, str):
        return True  # JSON Schema type check handles nonstrings.
    utc_key(value)
    return True

def meal_fixture(carbs=None):
    row=dict(rowId="row-a",productId="synthetic-a",nutrientSource="synthetic-source",
             productVersion="v1",portion=1,portionUnit="g",carbsG=carbs,
             proteinG=None,fatG=None,kcal=None)
    return dict(items=[row],carbsG=carbs,proteinG=None,fatG=None,kcal=None)

def valid(name, value):
    validator = Draft202012Validator(dict(SCHEMA, **{"$ref": "#/$defs/" + name}), format_checker=CHECKER)
    if not validator.is_valid(value):
        return False
    if name in ("MealPayload","MealPlan"):
        rows=value["items"]
        if len({x["rowId"] for x in rows})!=len(rows):
            return False
        for key in ("carbsG","proteinG","fatG","kcal"):
            numbers=[r[key] for r in rows]
            if any(v is not None and not math.isfinite(v) for v in numbers):
                return False
            total=value[key]
            if total is not None and not math.isfinite(total):
                return False
            if any(v is None for v in numbers):
                if total is not None: return False
            elif total is None or Decimal(str(total))!=sum((Decimal(str(v)) for v in numbers),Decimal(0)):
                return False
        return True
    if name == "FactEnvelope" and value["kind"]=="MEAL":
        return valid("MealPayload",value["payload"])
    if name == "Correction":
        if value["newState"]=="VOIDED": return True
        if utc_key(value["correctionConfirmedAtUtc"]) < utc_key(value["occurredAtUtc"]): return False
        return value["kind"]!="MEAL" or valid("MealPayload",value["payload"])
    if name == "CorrectionReceipt":
        return value["recordVersion"]==value["previousRecordVersion"]+1
    if name == "SubmitFact":
        if utc_key(value["confirmedAtUtc"]) < utc_key(value["occurredAtUtc"]):
            return False
        if value["kind"]=="MEAL":
            return valid("MealPayload",value["payload"])
        return True
    if name == "Coverage":
        return utc_key(value["windowStartUtc"]) <= utc_key(value["windowEndUtc"])
    if name == "JournalQuery":
        return utc_key(value["windowStartUtc"]) < utc_key(value["windowEndUtc"])
    if name == "JournalPage":
        stamp, cover, items = value["stamp"], value["coverage"], value["items"]
        if not valid("Coverage", cover) or utc_key(cover["windowEndUtc"]) > utc_key(stamp["asOfUtc"]):
            return False
        keys = []
        for item in items:
            if not valid("FactEnvelope",item): return False
            t = utc_key(item["occurredAtUtc"])
            if item["profileId"] != stamp["profileId"] or not utc_key(cover["windowStartUtc"]) <= t < utc_key(cover["windowEndUtc"]):
                return False
            keys.append((t,item["factId"]))
        return len({i["factId"] for i in items}) == len(items) and keys == sorted(keys)
    if name == "ChangesPage":
        stamp, changes = value["stamp"], value["changes"]
        if value["afterRevision"] > stamp["revision"]:
            return False
        keys = [(x["revision"], x["ordinal"]) for x in changes]
        if keys != sorted(set(keys)):
            return False
        return all(value["afterRevision"] < x["revision"] <= stamp["revision"] and
                   x["fact"]["profileId"] == stamp["profileId"] and valid("FactEnvelope",x["fact"]) for x in changes)
    if name == "RegistryEntry":
        return value["apiMin"] <= value["apiMax"]
    if name == "ModelResult":
        if not valid("Coverage", value["coverage"]):
            return False
        if utc_key(value["asOfUtc"]) >= utc_key(value["validUntilUtc"]):
            return False
        if utc_key(value["coverage"]["windowEndUtc"]) > utc_key(value["asOfUtc"]):
            return False
        point, interval = value["value"], value["range"]
        if point is not None and not math.isfinite(point):
            return False
        if interval is not None:
            lo, hi = interval["lower"], interval["upper"]
            if not (math.isfinite(lo) and math.isfinite(hi) and lo <= hi):
                return False
            if point is not None and not lo <= point <= hi:
                return False
        return True
    return True

class ContractTests(unittest.TestCase):
    def test_schema(self):
        Draft202012Validator.check_schema(SCHEMA)
    def test_stamp(self):
        self.assertTrue(valid("SnapshotStamp", STAMP))
        self.assertTrue(valid("SnapshotStamp", dict(STAMP, futureOptional="ok")))
    def test_stamp_required(self):
        for key in STAMP:
            with self.subTest(key=key):
                self.assertFalse(valid("SnapshotStamp", {k:v for k,v in STAMP.items() if k != key}))
    def test_revision(self):
        for key in ("revision", "inputRevision", "restoreEpoch", "settingsRevision"):
            for val in (-1, 1.5, True, None, "1"):
                with self.subTest(key=key, val=val):
                    self.assertFalse(valid("SnapshotStamp", dict(STAMP, **{key:val})))
    def test_major(self):
        self.assertFalse(valid("SnapshotStamp", dict(STAMP, apiMajor=2)))
    def test_utc(self):
        for val in ("yesterday", "2026-13-01T00:00:00Z", "2026-02-29T00:00:00Z", "2026-04-31T00:00:00Z", "2026-01-01T24:00:00Z", "2026-01-01T00:00:60Z", "2026-01-01T00:00:00+01:00", "2026-01-01T00:00:00.1234567890Z", "2026-01-01T00:00:00Z\n"):
            with self.subTest(value=val):
                self.assertFalse(valid("SnapshotStamp", dict(STAMP, asOfUtc=val)))
                self.assertFalse(valid("Coverage", dict(COVER, windowStartUtc=val)))
                self.assertFalse(valid("Coverage", dict(COVER, windowEndUtc=val)))
        for val in ("2028-02-29T00:00:00Z", "2026-01-01T00:00:00.123456789Z"):
            self.assertTrue(valid("SnapshotStamp", dict(STAMP, asOfUtc=val)))
    def test_nanosecond_window(self):
        self.assertFalse(valid("Coverage", dict(COVER, windowStartUtc="2026-01-01T00:00:00.000000002Z", windowEndUtc="2026-01-01T00:00:00.000000001Z")))
        self.assertTrue(valid("Coverage", dict(COVER, windowStartUtc="2026-01-01T00:00:00.000000001Z", windowEndUtc="2026-01-01T00:00:00.000000002Z")))
    def test_coverage_unknown(self):
        self.assertTrue(valid("Coverage", COVER))
        self.assertTrue(valid("Coverage", dict(COVER, realHistoryStatus="UNKNOWN")))
        self.assertFalse(valid("Coverage", dict(COVER, realHistoryStatus="COMPLETE")))
    def test_coverage_proof(self):
        self.assertFalse(valid("Coverage", dict(COVER, realHistoryStatus="PROVEN")))
        self.assertFalse(valid("Coverage", dict(COVER, realHistoryStatus="PROVEN", evidenceRef="")))
        self.assertTrue(valid("Coverage", dict(COVER, realHistoryStatus="PROVEN", evidenceRef="synthetic-proof")))
    def test_coverage_window(self):
        self.assertFalse(valid("Coverage", dict(COVER, windowStartUtc="2026-01-03T00:00:00Z")))
    def test_ports_exhaustive(self):
        read = {"registry/read","readSnapshot","readPage","readChanges"}
        correct = {"requestCorrection","lookupReceipt"}
        expected = {
            "M00":{"registry/read","import","restore","settings/write","registry/write"},
            "M01":read | correct | {"readModelResult"},
            "M02":read | correct | {"effectiveSettings","submitMealPlan","submitMealFact","readModelResult"},
            "M03":read | correct | {"submitInjectionFact"},
            "M04":read | {"effectiveSettings","publishModelResult"},
            "M05":read | {"effectiveSettings","publishModelResult"},
            "M06":read | {"effectiveSettings","publishModelResult","readModelResult"},
        }
        universe = set.union(*expected.values()) | {"unknown"}
        for module in list(expected) + ["UNKNOWN"]:
            for port in universe:
                with self.subTest(module=module, port=port):
                    self.assertEqual(valid("PortDeclaration",dict(moduleId=module,port=port)), port in expected.get(module,set()))
    def test_ports(self):
        for module, port in [("M01","readSnapshot"),("M02","submitMealFact"),("M03","submitInjectionFact"),("M04","publishModelResult"),("M05","effectiveSettings"),("M06","readModelResult"),("M00","restore")]:
            self.assertTrue(valid("PortDeclaration",dict(moduleId=module,port=port)))
        for module, port in [("M01","submitInjectionFact"),("M02","restore"),("M03","submitMealFact"),("M04","submitInjectionFact"),("M05","registry/write"),("M06","submitInjectionFact"),("UNKNOWN","readSnapshot"),("M01","unknown")]:
            self.assertFalse(valid("PortDeclaration",dict(moduleId=module,port=port)))


    def test_registry(self):
        entry=dict(moduleId="M01",packageName="org.example.synthetic",signingCertSha256="a"*64,
                   apiMin=1,apiMax=1,capabilities=["readSnapshot"],enabled=False,visible=True,installedVersionCode=1)
        self.assertTrue(valid("RegistryEntry",entry))
        for change in (dict(apiMin=2),dict(signingCertSha256="x"*64),dict(packageName="bad"),dict(capabilities=["readSnapshot","readSnapshot"]),dict(enabled=1)):
            self.assertFalse(valid("RegistryEntry",dict(entry,**change)))

    def test_meal_plan_fact_separation(self):
        plan=dict(planId="p",profileId="synthetic",createdAtUtc=STAMP["asOfUtc"],**meal_fixture())
        self.assertTrue(valid("MealPlan",plan))
        self.assertFalse(valid("FactEnvelope",plan))
        for carbs in (None,0,1):
            self.assertTrue(valid("MealPayload",meal_fixture(carbs)))
        for payload in (dict(portion=1,portionUnit="g"),dict(portion=0,portionUnit="g",carbsG=0),dict(portion=1,portionUnit="kg",carbsG=0),dict(portion=1,portionUnit="g",carbsG=-1)):
            self.assertFalse(valid("MealPayload",payload))

    def test_fact_kind_owner(self):
        t=STAMP["asOfUtc"]
        fact=dict(factId="f",profileId="synthetic",ownerModuleId="M02",kind="MEAL",recordVersion=1,source="synthetic",state="CONFIRMED",occurredAtUtc=t,confirmedAtUtc=t,recordedAtUtc=t,idempotencyKey="k",payload=meal_fixture())
        self.assertTrue(valid("FactEnvelope",fact))
        for change in (dict(ownerModuleId="M03"),dict(kind="INJECTION"),dict(state="CALCULATED"),dict(recordVersion=0),dict(confirmedAtUtc=None)):
            self.assertFalse(valid("FactEnvelope",dict(fact,**change)))
        self.assertTrue(valid("FactEnvelope",dict(fact,state="VOIDED")))

    def test_meal_multiple_items(self):
        m=meal_fixture(0.1)
        b=dict(m["items"][0],rowId="row-b",productId="synthetic-b",portionUnit="ml",carbsG=0.2)
        both=dict(m,items=m["items"]+[b],carbsG=0.3)
        self.assertTrue(valid("MealPayload",both))
        self.assertFalse(valid("MealPayload",dict(both,carbsG=0.30000000000000004)))
        self.assertFalse(valid("MealPayload",dict(both,items=m["items"]+[dict(b,rowId="row-a")])))
        unknown=dict(both,items=m["items"]+[dict(b,carbsG=None)],carbsG=None)
        self.assertTrue(valid("MealPayload",unknown))
        self.assertFalse(valid("MealPayload",dict(unknown,carbsG=0.1)))
        for changes in (dict(portionUnit="kg"),dict(portion=0),dict(productVersion=""),dict(carbsG=-1)):
            self.assertFalse(valid("MealPayload",dict(m,items=[dict(m["items"][0],**changes)])))
        self.assertFalse(valid("MealPayload",dict(m,items=[])))
        self.assertFalse(valid("MealPayload",dict(m,items=[dict(m["items"][0],rowId=str(i)) for i in range(501)])))
        t=STAMP["asOfUtc"]
        fact=dict(factId="f",profileId="synthetic",ownerModuleId="M02",kind="MEAL",recordVersion=1,source="synthetic",state="CONFIRMED",occurredAtUtc=t,confirmedAtUtc=t,recordedAtUtc=t,idempotencyKey="k",payload=both)
        self.assertTrue(valid("FactEnvelope",fact))
        self.assertFalse(valid("FactEnvelope",dict(fact,payload=dict(both,carbsG=0.2))))
        corr=dict(factId="f",profileId="synthetic",restoreEpoch=0,expectedRecordVersion=1,requestId="r",kind="MEAL",newState="CONFIRMED",payload=both,occurredAtUtc=t,correctionConfirmedAtUtc=t)
        self.assertTrue(valid("Correction",corr))
        self.assertFalse(valid("Correction",dict(corr,payload=dict(both,carbsG=None))))

    def test_injection_fact_format_only(self):
        payload=dict(amountUnits=1,insulinClass="RAPID",medicationId="synthetic")
        self.assertTrue(valid("InjectionPayload",payload))
        for change in (dict(amountUnits=0),dict(amountUnits=-1),dict(insulinClass="UNKNOWN"),dict(calculated=True)):
            self.assertFalse(valid("InjectionPayload",dict(payload,**change)))

    def test_cgm_quality(self):
        t=STAMP["asOfUtc"]
        p=dict(rawValue=None,rawUnit="UNKNOWN",normalizedValueMmolL=None,measuredAtUtc=t,receivedAtUtc=t,sourceId="synthetic",quality="UNKNOWN",freshness="UNKNOWN",trend=None)
        self.assertTrue(valid("CgmPayload",p))
        self.assertFalse(valid("CgmPayload",dict(p,quality="VALID")))
        self.assertTrue(valid("CgmPayload",dict(p,quality="VALID",rawValue=1,rawUnit="mmol/L",normalizedValueMmolL=1)))
        self.assertFalse(valid("CgmPayload",dict(p,rawUnit="unknown")))

    def test_correction(self):
        t=STAMP["asOfUtc"]
        corr=dict(factId="f",profileId="synthetic",restoreEpoch=0,expectedRecordVersion=1,requestId="r",kind="MEAL",newState="VOIDED",correctionConfirmedAtUtc=t)
        self.assertTrue(valid("Correction",corr))
        for change in (dict(expectedRecordVersion=0),dict(kind="CGM"),dict(ownerModuleId="M02"),
                       dict(payload=meal_fixture()),dict(occurredAtUtc=t),dict(restoreEpoch=-1)):
            self.assertFalse(valid("Correction",dict(corr,**change)))
        self.assertFalse(valid("Correction",dict(corr,newState="CONFIRMED")))
        replace=dict(corr,newState="CONFIRMED",payload=meal_fixture(),occurredAtUtc=t)
        self.assertTrue(valid("Correction",replace))
        self.assertFalse(valid("Correction",dict(replace,correctionConfirmedAtUtc="2025-12-31T23:59:59Z")))
        self.assertFalse(valid("Correction",dict(replace,kind="INJECTION")))
        self.assertTrue(valid("Correction",dict(replace,kind="INJECTION",payload=dict(amountUnits=1,insulinClass="RAPID",medicationId="synthetic"))))
    def test_correction_receipt(self):
        r=dict(requestId="r",profileId="synthetic",restoreEpoch=0,revision=2,outcome="COMMITTED",
               actorModuleId="M01",factOwnerModuleId="M02",kind="MEAL",factId="f",
               previousRecordVersion=1,recordVersion=2,newState="VOIDED",operationDigest="a"*64)
        self.assertTrue(valid("CorrectionReceipt",r))
        self.assertTrue(valid("CorrectionReceipt",dict(r,actorModuleId="M02")))
        self.assertTrue(valid("CorrectionReceipt",dict(r,actorModuleId="M03",factOwnerModuleId="M03",kind="INJECTION")))
        for change in (dict(actorModuleId="M03"),dict(actorModuleId="M04"),dict(factOwnerModuleId="M03"),
                       dict(recordVersion=1),dict(recordVersion=3),dict(operationDigest="bad"),dict(outcome="DENIED")):
            self.assertFalse(valid("CorrectionReceipt",dict(r,**change)))
        q=dict(profileId="synthetic",requestId="r",restoreEpoch=0,operationKind="CORRECT_FACT")
        self.assertTrue(valid("ReceiptLookup",q))
        self.assertFalse(valid("ReceiptLookup",{k:v for k,v in q.items() if k!="operationKind"}))

    def test_receipt_outcomes(self):
        base=dict(requestId="r",profileId="synthetic",ownerModuleId="M02",payloadDigest="a"*64,
                  revision=1,restoreEpoch=0,outcome="COMMITTED",factId="f",recordVersion=1)
        self.assertTrue(valid("Receipt",base))
        for key in base:
            self.assertFalse(valid("Receipt",{k:v for k,v in base.items() if k!=key}))
        for changes in (dict(payloadDigest="bad"),dict(ownerModuleId="M01"),dict(outcome="UNKNOWN_OUTCOME"),
                        dict(recordVersion=0),dict(profileId=""),dict(restoreEpoch=-1)):
            self.assertFalse(valid("Receipt",dict(base,**changes)))
        for outcome in ("UNKNOWN_OUTCOME","CONFLICT","DENIED","DISABLED","NOT_AVAILABLE"):
            self.assertTrue(valid("OperationError",dict(outcome=outcome)))
            self.assertFalse(valid("OperationError",dict(outcome=outcome,factId="f")))
            self.assertFalse(valid("OperationError",dict(outcome=outcome,profileId="synthetic")))
        self.assertFalse(valid("OperationError",dict(outcome="COMMITTED")))
    
    def test_submit_fact(self):
        t=STAMP["asOfUtc"]
        base=dict(requestId="r",profileId="synthetic",restoreEpoch=0,kind="MEAL",
                  occurredAtUtc=t,confirmedAtUtc=t,payload=meal_fixture())
        self.assertTrue(valid("SubmitFact",base))
        for field in ("ownerModuleId","factId","recordVersion","recordedAtUtc","payloadDigest","calculated"):
            self.assertFalse(valid("SubmitFact",dict(base,**{field:"untrusted"})))
        self.assertFalse(valid("SubmitFact",dict(base,kind="CGM")))
        self.assertFalse(valid("SubmitFact",dict(base,confirmedAtUtc=None)))
        self.assertFalse(valid("SubmitFact",dict(base,confirmedAtUtc="2025-12-31T23:59:59Z")))
        self.assertFalse(valid("SubmitFact",dict(base,payload=dict(meal_fixture(),carbsG=0))))
        self.assertTrue(valid("SubmitFact",dict(base,kind="INJECTION",payload=dict(amountUnits=1,insulinClass="RAPID",medicationId="synthetic"))))

    def model_fixture(self):
        return dict(modelId="COB",modelVersion="synthetic-v1",scope="TEST",
                    profileId="synthetic",asOfUtc="2026-01-02T00:00:00Z",
                    validUntilUtc="2026-01-02T00:01:00Z",inputRevision=3,
                    restoreEpoch=0,settingsRevision=1,inputDigest="a"*64,
                    coverage=dict(COVER,realHistoryStatus="PROVEN",evidenceRef="synthetic-proof"),
                    status="MODEL_ESTIMATE",reasons=[],unit="g",value=None,
                    range=dict(lower=1,upper=2),eligibility="NOT_FOR_TREATMENT")

    def test_model_range_not_point(self):
        m=self.model_fixture()
        self.assertTrue(valid("ModelResult",m))
        self.assertIsNone(m["value"])
        for change in (dict(range=None),dict(range=dict(lower=2,upper=1)),
                       dict(value=3),dict(value=float("inf")),dict(value=float("nan")),
                       dict(range=dict(lower=0,upper=float("inf")))):
            self.assertFalse(valid("ModelResult",dict(m,**change)))
        self.assertTrue(valid("ModelResult",dict(m,value=1,range=None)))

    def test_model_unknown_never_zero(self):
        m=self.model_fixture()
        for status in ("UNKNOWN","INVALID","STALE"):
            x=dict(m,status=status,value=None,range=None,reasons=["synthetic-reason"])
            self.assertTrue(valid("ModelResult",x))
            for change in (dict(value=0),dict(range=dict(lower=0,upper=0)),dict(reasons=[])):
                self.assertFalse(valid("ModelResult",dict(x,**change)))

    def test_model_coverage_and_time(self):
        m=self.model_fixture()
        for change in (dict(coverage=COVER),dict(coverage=dict(m["coverage"],selectionComplete=False)),
                       dict(coverage=dict(m["coverage"],windowStartUtc="2026-01-03T00:00:00Z")),
                       dict(coverage=dict(m["coverage"],windowEndUtc="2026-01-03T00:00:00Z")),
                       dict(validUntilUtc=m["asOfUtc"]),dict(validUntilUtc="2025-12-31T00:00:00Z")):
            self.assertFalse(valid("ModelResult",dict(m,**change)))

    def test_model_scope_units_and_provenance(self):
        m=self.model_fixture()
        for change in (dict(unit="U"),dict(scope="PRODUCTION"),dict(eligibility="APPROVED"),
                       dict(modelId="IOB"),dict(modelId="CALC",unit="U",scope="RESEARCH"),
                       dict(inputDigest="bad"),dict(inputRevision=-1),dict(restoreEpoch=-1)):
            self.assertFalse(valid("ModelResult",dict(m,**change)))
        self.assertTrue(valid("ModelResult",dict(m,modelId="IOB",unit="U")))
        self.assertTrue(valid("ModelResult",dict(m,modelId="CALC",unit="U",scope="TEST")))


    def journal_fact(self, key="f", time="2026-01-01T01:00:00Z"):
        return dict(factId=key,profileId="synthetic",ownerModuleId="M02",kind="MEAL",recordVersion=1,
                    source="synthetic",state="CONFIRMED",occurredAtUtc=time,confirmedAtUtc=time,recordedAtUtc=time,
                    idempotencyKey=key,payload=meal_fixture())

    def journal_page(self):
        return dict(stamp=dict(STAMP,asOfUtc="2026-01-02T00:00:00Z"),coverage=COVER,
                    items=[self.journal_fact("a"),self.journal_fact("b")],nextCursor=None,transferComplete=True)

    def test_journal_query(self):
        q=dict(profileId="synthetic",windowStartUtc=COVER["windowStartUtc"],
               windowEndUtc=COVER["windowEndUtc"],kinds=["CGM","MEAL"],pageSize=500)
        self.assertTrue(valid("JournalQuery",q))
        for change in (dict(pageSize=0),dict(pageSize=501),dict(kinds=[]),dict(kinds=["MEAL","MEAL"]),
                       dict(kinds=["PLAN"]),dict(windowEndUtc=q["windowStartUtc"]),dict(ownerModuleId="M01")):
            self.assertFalse(valid("JournalQuery",dict(q,**change)))
        self.assertTrue(valid("PageRequest",dict(cursor="opaque")))
        for x in ({},dict(cursor=""),dict(cursor="opaque",profileId="other")):
            self.assertFalse(valid("PageRequest",x))

    def test_journal_page(self):
        p=self.journal_page()
        self.assertTrue(valid("JournalPage",p))
        self.assertFalse(valid("JournalPage",dict(p,items=list(reversed(p["items"])))))
        self.assertFalse(valid("JournalPage",dict(p,items=[p["items"][0],p["items"][0]])))
        self.assertFalse(valid("JournalPage",dict(p,items=[dict(p["items"][0],profileId="other")])))
        self.assertFalse(valid("JournalPage",dict(p,items=[self.journal_fact(time=COVER["windowEndUtc"])])))
        self.assertFalse(valid("JournalPage",dict(p,nextCursor="opaque")))
        self.assertTrue(valid("JournalPage",dict(p,coverage=dict(COVER,selectionComplete=False),nextCursor="opaque",transferComplete=False)))
        self.assertTrue(valid("JournalPage",dict(p,coverage=dict(COVER,selectionComplete=False))))
        self.assertTrue(valid("JournalPage",dict(p,nextCursor="opaque",transferComplete=False)))
        self.assertFalse(valid("JournalPage",dict(p,transferComplete=False)))
        self.assertTrue(valid("JournalPage",dict(p,items=[])))
        self.assertEqual(p["coverage"]["realHistoryStatus"],"NOT_PROVEN")

    def test_changes_and_receipt_lookup(self):
        q=dict(profileId="synthetic",afterRevision=1,restoreEpoch=0,pageSize=1)
        self.assertTrue(valid("ChangesRequest",q))
        self.assertFalse(valid("ChangesRequest",dict(q,restoreEpoch=-1)))
        p=dict(stamp=STAMP,afterRevision=1,changes=[dict(revision=2,ordinal=0,fact=self.journal_fact())],nextCursor=None,transferComplete=True)
        self.assertTrue(valid("ChangesPage",p))
        for change in (dict(afterRevision=6),dict(changes=[dict(revision=1,ordinal=0,fact=self.journal_fact())]),
                       dict(changes=[dict(revision=6,ordinal=0,fact=self.journal_fact())]),dict(changes=p["changes"]*2)):
            self.assertFalse(valid("ChangesPage",dict(p,**change)))
        self.assertTrue(valid("ChangesPage",dict(p,changes=p["changes"]+[dict(revision=2,ordinal=1,fact=self.journal_fact("b"))])))
        self.assertFalse(valid("ChangesPage",dict(p,changes=p["changes"]+[dict(revision=2,ordinal=0,fact=self.journal_fact("b"))])))
        self.assertFalse(valid("ChangesPage",dict(p,changes=[dict(revision=2,ordinal=-1,fact=self.journal_fact())])))
        self.assertTrue(valid("ChangesPage",dict(p,transferComplete=False,nextCursor="opaque")))
        self.assertFalse(valid("ChangesPage",dict(p,transferComplete=False)))
        self.assertTrue(valid("ReceiptLookup",dict(profileId="synthetic",requestId="r",restoreEpoch=0,operationKind="CREATE_FACT")))
        self.assertFalse(valid("ReceiptLookup",dict(profileId="synthetic",requestId="r",restoreEpoch=-1,operationKind="CREATE_FACT")))
        self.assertFalse(valid("ReceiptLookup",dict(profileId="synthetic",requestId="r",restoreEpoch=0,operationKind="CREATE_FACT",ownerModuleId="M01")))

if __name__ == "__main__":
    unittest.main(verbosity=2)
