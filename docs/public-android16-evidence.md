# Public migration: Android 16 evidence

These tests ran on standard GitHub-hosted Ubuntu runners in this public project. They used a fresh emulator, synthetic inputs, and disposable signing keys. The jobs did not publish APKs, test records, or keys. Each result applies to its own exact build, not to an owner-signed APK.

| Check | What was observed | Evidence |
| --- | --- | --- |
| Ready test environment | Clean API 36 emulator booted; no app was tested in this job. | [Runner smoke](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49500286359) |
| Source status expiry | Synthetic xDrip status became visible and then expired 23.49 seconds from the original check, without a new clock on return. This verifies status only, not measured values or history. | [GP160](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49504397884) |
| Mixed plan read-only review | Both saved row types were presented in order with their independent incomplete-composition reasons. Cancellation and restart preserved both rows; the journal stayed empty. No dose or timer was produced. | [GP162](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49505762514) |
| Signed module lifecycle | One APK accepted v1 and v2 from the pinned temporary module signer, rejected a foreign signer, and rolled back to v1. The two synthetic plan rows, empty journal, APK hash, install time and last update time were unchanged through restart. | [GP164](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49508010738) |
| In-place upgrade | A historical 1002 test-only build with two linked synthetic records was replaced by ordinary 1017 with the same disposable signer. The linked meal ID, install time and original M01 package survived a restart. Not a test of the owner’s records. | [GP165](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49510068926) |
| Restore request continuity | On an isolated ledger with synthetic records, the journal restored its historical link and digest, refused old-epoch lookups, did not reissue an old receipt in the new epoch, and returned the same receipt when a new request was repeated. No ordinary APK restore UI was tested. | [GP168](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49515458092) |
| Native encrypted-copy preview | Same product code distinguished an occupied journal from an empty journal during read-only review of a populated synthetic archive. The occupied journal retained its linked meal. The fresh single-APK profile remained empty, and the selected file's hash was unchanged. This does not test import. | [Occupied, R2](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49518033370/job/152449782116) · [Empty, R3](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49519077413/job/152453472555) |

The module and APK signers are distinct. Production source does not include a module key: until a separately approved public SPKI is configured, module import must refuse. The summary used here is nonmedical test arithmetic. Medical calculations, real CGM, owner signing, existing owner data migration, and complete device acceptance remain unverified. Do not use these test results as a release approval.

## Build and signing checks (no emulator)

- [GP166](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49512257036): the opt-in keyless build produced one aligned, unsigned CORE APK and its SHA-256 manifest. No APK was uploaded or installed.
- [GP167](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49513813914): separate build and signing steps on one runner used a disposable APK key. The verifier confirmed the Android v3 signature, the expected certificate, and identical contents for all six archive entries. It rejected a wrong input hash, a wrong certificate, and a modified APK signed by the expected test key. This is not a production signing or an isolated signer test.
