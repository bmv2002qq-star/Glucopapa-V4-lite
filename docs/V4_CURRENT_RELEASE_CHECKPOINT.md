# Glucopapa V4 Lite: single-CORE technical checkpoint — 2026-12-16

**Runtime anchor:** `0dd4666170177069b1984b62ea97be316f24185d`.
**Not an owner release.** Do not use an APK from these public QA workflows for care or migration of personal data.
The default four-APK release workflow is not an accepted release route for this candidate.

| Scope | Evidence | Limit |
|---|---|---|
| Read-only products/menu; module confirmation and rollback on one installation | [49885312605](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49885312605) | Disposable signer; three synthetic draft rows, including one saved under the later module version, retained after restart and rollback. |
| Settings → Modules; profile gate and back navigation | [49887962640](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49887962640) | No journal mutation; local module manager only. |
| Plate heading follows saved state and restart | [49890234300](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49890234300) | Draft review stays read-only; dose and timer stay unavailable. |
| Two separate factual injection entries | [49890664286](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49890664286) | Empty/cancel write nothing. Two explicit synthetic facts retained, with no inferred meal link. |
| Combined Home navigation | [49893158430](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49893158430) | Runtime at `7d839569911ca21038d1f3aad560d1952fcf3ac4`; retry only changed the probe. |
| xDrip settings diagnostic | [49893287544](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49893287544) | On the runtime anchor: manual check only; unconfigured source produces no read, archive, or journal entry. Not physical CGM provenance. |

Both latest navigation and diagnostic runs used ordinary single CORE on disposable Android 16 emulators. The diagnostic branch diverges from the first navigation workflow commit only by the two diagnostic runtime files and its own test/workflow; the navigation retry changed only its probe. The difference is not a new native treatment feature.

## Late 16 Dec additions

The runtime change since the diagnostic anchor is `8f3d1c4ec8f03afa88d85f9f0956b919d549a1e4`: owner export and recovery are reached via Settings rather than duplicated on Home. The code handling export and restore is unchanged.

- [Android 16 export entry](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49899503268): opened export from Settings, cancelled, and the synthetic journal remained empty. No backup was written by this run.
- [Android 16 pinned restore entry](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49900019725): after creating an empty profile with no grants, opened recovery from Settings, cancelled without importing, and the journal remained empty. The APK had a disposable fixture certificate, not the owner certificate.
- [Android 16 own catalogue after module rollback](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49901789834): one synthetic own card created during v2 retained its source, unit basis, shown revision, explicit zero and unknown field after v2→v1 and process restart. Journal remained empty and installation stayed unchanged. The signer was disposable and this is not an owner-data migration or approval.
- [Web archive isolation](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49896755258): synthetic archive point was retained, not shown in the approved graph, and exact journal fact/revision stayed unchanged. No live CGM provenance evidence.
- [LOW/HIGH evidence](V4_LOW_HIGH_EVIDENCE.md) distinguishes independent component comparisons from missing integrated expected outputs. Medication calculations remain disabled.

The encrypted journal archive covers confirmed facts, corrections and receipts, not a device-wide backup. The plan has its own file; current unified catalogue import is not evidence of catalogue export. Journal backup coverage and data preservation during a signed APK or module update are separate checks.

## Build input to retain

The staged unsigned 1027 was prepared from `9d54bebe8a464a591df73b54e488bcd427c0305a`. It predates the tested Settings navigation change and is not the next signing input. The [source comparison](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/compare/9d54bebe8a464a591df73b54e488bcd427c0305a...85cade5869bdff2edf3a5208d183cf3640552421) identifies `WorkCoreActivity.java` as the only changed app source in that range. Later CI-only and documentation changes do not themselves require repeating successful runtime checks. Build the release input from the current reviewed runtime only, record the actual new unsigned APK SHA-256, and verify the version exceeds the installed baseline before applying the existing owner signature. Never substitute the old staged artifact or a disposable-signed APK.

## Required before owner delivery

- Confirm the separately approved module public-key fingerprint and test update/rollback on the exact owner-signed CORE. A valid CORE APK signing certificate does not bind module trust.
- Apply the existing owner CORE signature only after the release inputs are independently checked. Verify in-place upgrade from original CORE 1002 and logical preservation of records, settings and drafts; never uninstall or use a personal profile for destructive QA. Neither a disposable signer nor a matching historical certificate proves migration on the exact candidate.
- Validate provenance and completeness before accepting real sensor history. Web preview and archive are not the trusted journal or inputs to clinical calculations.
- Keep calculation and timer disabled until independently reviewed expected values and integration evidence exist for the affected clinical routes. Do not promote reference-only food estimates to clinical inputs.
- Verify the exact final artifact against approved screens, the change list and the private owner checklist. Retain existing successful evidence when the tested code and contract are unchanged; run a narrow regression for changed or newly combined behavior. Do not publish the personal APK, catalogue file or private keys.
