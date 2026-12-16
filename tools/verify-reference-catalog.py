#!/usr/bin/env python3
"""Check V4 Lite's reference-only catalogue without importing into application data."""
import argparse
import hashlib
import json
import math
import re
import stat
import sys
from pathlib import Path

MAX_BYTES = 4 * 1024 * 1024
REVISION = "0b52de6722c36e957dd096fcf4dbf1f86ac4f33b498f8c3fb1cfba89746c4b50"
HEX = re.compile(r"[0-9a-f]{64}")
ID = re.compile(r"[A-Za-z0-9][A-Za-z0-9._:-]{0,95}")
NUMBERS = ("protein", "fat", "carbs", "kcal", "fiber", "glycemicIndex")
TEXT = ("name", "category", "source", "note")
OPTIONAL_TEXT = {
    "glycemicIndexNote", "kcalMethod", "macroAccuracy", "macroUncertainty",
    "menuEvidence", "portionWeightSource", "sourceAsOf",
}
REQUIRED = set(NUMBERS + TEXT) | {
    "id", "kind", "catalogRevision", "verificationStatus", "ownerCatalogApproval",
    "allergens", "basis", "unit", "venueId", "nutritionStatus", "glycemicIndexStatus",
}
OPTIONAL = OPTIONAL_TEXT | {"ingredientsKnown", "suggestedAmount"}
NUTRITION_BY_KIND = {
    "product": {"approx_recipe", "legacy_reference"},
    "venue_item": {"menu_named_estimated_macros"},
}
GI_UNKNOWN = {"not_applicable_no_carbohydrates", "not_applicable_very_low_carbs"}


class Invalid(ValueError):
    pass


def require(ok, reason):
    if not ok:
        raise Invalid(reason)


def distinct_keys(pairs):
    result = {}
    for key, value in pairs:
        require(key not in result, "duplicate JSON key")
        result[key] = value
    return result


def parse_constant(_):
    raise Invalid("non-finite JSON number")


def parse_int(value):
    require(len(value) <= 128, "oversized JSON integer")
    return int(value)


def string(value):
    return (type(value) is str and bool(value.strip()) and len(value) <= 8192
            and all(not (0xD800 <= ord(c) <= 0xDFFF or ord(c) == 0) for c in value))


def id_ok(value):
    return type(value) is str and ID.fullmatch(value) is not None


def one_of(value, allowed):
    return type(value) is str and value in allowed


def nonnegative_number_or_null(value):
    return value is None or (type(value) in (int, float) and math.isfinite(value) and value >= 0)


def validate(raw, revision=REVISION):
    require(0 < len(raw) <= MAX_BYTES, "catalogue size outside limit")
    try:
        data = json.loads(raw.decode("utf-8"), object_pairs_hook=distinct_keys,
                          parse_constant=parse_constant, parse_int=parse_int)
    except (UnicodeDecodeError, json.JSONDecodeError, RecursionError) as exc:
        raise Invalid("invalid UTF-8 JSON or excessive nesting") from exc
    require(type(data) is dict and set(data) == {"version", "venues", "items"}, "invalid root fields")
    ver = data["version"]
    require(type(ver) is str and HEX.fullmatch(ver) and ver == revision, "catalogue revision differs from approved input")
    venues, cards = data["venues"], data["items"]
    require(type(venues) is list and 0 <= len(venues) <= 1000, "invalid venues list")
    require(type(cards) is list and 0 < len(cards) <= 20000, "invalid items list")
    venue_ids = set()
    for row, venue in enumerate(venues, 1):
        require(type(venue) is dict and set(venue) == {"id", "name"}, f"invalid venue fields at {row}")
        vid = venue["id"]
        require(id_ok(vid) and vid not in venue_ids, f"invalid or duplicate venue ID at {row}")
        require(string(venue["name"]), f"invalid venue name at {row}")
        venue_ids.add(vid)

    item_ids, used_venues = set(), set()
    for row, item in enumerate(cards, 1):
        require(type(item) is dict and REQUIRED <= set(item) <= REQUIRED | OPTIONAL,
                f"invalid item fields at {row}")
        iid, kind, vid = item["id"], item["kind"], item["venueId"]
        require(id_ok(iid) and iid not in item_ids, f"invalid or duplicate item ID at {row}")
        item_ids.add(iid)
        require(item["catalogRevision"] == ver, f"mixed revision at {row}")
        require(item["verificationStatus"] == "reference_unverified"
                and item["ownerCatalogApproval"] == "APPROVED", f"invalid reference status at {row}")
        require(item["allergens"] is None and item.get("ingredientsKnown", False) is False,
                f"unexpected allergy/ingredient assertion at {row}")
        require((item["basis"], item["unit"]) in (("per_100g", "г"), ("per_100ml", "мл")),
                f"invalid basis/unit at {row}")
        require(one_of(kind, NUTRITION_BY_KIND), f"invalid item kind at {row}")
        require(one_of(item["nutritionStatus"], NUTRITION_BY_KIND[kind]), f"invalid nutrition status at {row}")
        if kind == "product":
            require(vid is None, f"product has a venue at {row}")
        else:
            require(id_ok(vid) and vid in venue_ids, f"unresolved item venue at {row}")
            used_venues.add(vid)
        require(all(string(item[k]) for k in TEXT), f"invalid reference text at {row}")
        require(all(string(item[k]) for k in OPTIONAL_TEXT.intersection(item)),
                f"invalid optional metadata at {row}")
        require(all(nonnegative_number_or_null(item[k]) for k in NUMBERS)
                and nonnegative_number_or_null(item.get("suggestedAmount")), f"invalid number at {row}")
        gi, gi_status = item["glycemicIndex"], item["glycemicIndexStatus"]
        require(one_of(gi_status, GI_UNKNOWN) if gi is None else gi_status == "heuristic_low_confidence",
                f"invalid index status at {row}")
    require(used_venues == venue_ids, "unreferenced venue metadata")
    return len(cards), len(venues)


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("catalogue", type=Path)
    p.add_argument("--stage-to", type=Path, help="Stage verified bytes to a new private build asset")
    p.add_argument("--expected-sha256", help="Independent SHA-256 for private build staging")
    args = p.parse_args(argv)
    if (args.stage_to is None) != (args.expected_sha256 is None):
        p.error("--stage-to and --expected-sha256 must be supplied together")
    try:
        require(stat.S_ISREG(args.catalogue.stat().st_mode), "catalogue must be a regular file")
        with args.catalogue.open("rb") as f:
            raw = f.read(MAX_BYTES + 1)
        items, venues = validate(raw)
        digest = hashlib.sha256(raw).hexdigest()
        if args.stage_to is not None:
            require(HEX.fullmatch(args.expected_sha256) and digest == args.expected_sha256,
                    "catalogue bytes differ from independently approved SHA-256")
            with args.stage_to.open("xb") as asset:
                asset.write(raw)
    except Invalid as exc:
        print(f"FAIL: {exc}", file=sys.stderr)
        return 1
    except OSError:
        print("FAIL: unable to read catalogue", file=sys.stderr)
        return 1
    print(f"PASS structural reference only: items={items} venues={venues} sha256={digest}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
