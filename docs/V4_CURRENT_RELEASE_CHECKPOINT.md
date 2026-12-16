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

## Required before owner delivery

- Confirm the separately approved module public-key fingerprint and test update/rollback on the exact owner-signed CORE. A valid CORE APK signing certificate does not bind module trust.
- Apply the existing owner CORE signature only after the release inputs are independently checked. Verify in-place upgrade from original CORE 1002 and logical preservation of records, settings and drafts; never uninstall or use a personal profile for destructive QA. Neither a disposable signer nor a matching historical certificate proves migration on the exact candidate.
- Validate provenance and completeness before accepting real sensor history. Web preview and archive are not the trusted journal or inputs to clinical calculations.
- Keep calculation and timer disabled until independently reviewed expected values and integration evidence exist for the affected clinical routes. Do not promote reference-only food estimates to clinical inputs.
- Verify the exact final artifact against approved screens, the change list and the private owner checklist. Retain existing successful evidence when the tested code and contract are unchanged; run a narrow regression for changed or newly combined behavior. Do not publish the personal APK, catalogue file or private keys.
