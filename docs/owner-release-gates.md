# V4 Lite: public evidence and the owner-release gates

Goal: a single installable owner-signed CORE, with the agreed V3 screens, in-app signed module updates, and data continuity. This document is **not** an acceptance record. Lab APKs, temporary certificates and synthetic records do not count as owner acceptance.

Most recent integrated public source covered here: `93f4a363362ec1a9c280c7880d21bcf2bf466d38`. On Android 16, [GP174](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49529477226/job/152489710691) opened the native restore and module file entry points in one installed, separately signed CORE and refused to read a missing xDrip source. CGM pins in that run were fictional; the positive sensor/history path was not tested.

## Remaining gate groups

1. **Verified live CGM and history provenance.** Require evidence from the correct configured source and actual device. Status expiry and a detected or missing provider do not verify readings or history.
2. **Medical calculations and reference outcomes.** Independent expected outcomes for the approved rules are not complete. No synthetic arithmetic or catalog-label data may substitute for validation.
3. **Q04 product and menu provenance.** The owner-entered catalog now disambiguates equal names and distinguishes zero from unknown. [GP173](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49526004042/job/152477577429). No verified reference catalog or menus are admitted by the historical HTML alone.
4. **Complete Q17 integration.** The read-only review is proven for the saved draft on synthetic data. The full agreed workflow with verified inputs and any authorized writes is not accepted.
5. **Signed module update and rollback, exact owner APK.** Temporary proof [GP164](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49508010738) is retained. The permanent owner module pin and the exact owner-signed APK are not verified by it.
6. **Owner journal and legacy continuity.** Standalone restore [GP172](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49523561389/job/152469121500) and in-place [GP165](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49510068926) passed with synthetic records and disposable certificates. They do not verify the owner's records or transfer from separate companion storage.
7. **Single owner-signed artifact.** Agree the exact source revision and code, verify approved signer lineage and unsigned payload digest independently, sign privately, verify the resulting immutable APK. No real keys, private data, or owner APK in public CI.
8. **Owner acceptance, exact APK.** Validate the required screen behavior and data continuity on the accepted build. Keep separate records of public lab evidence and personal acceptance.

Personal acceptance remaining: **0 of 11 passed**, eight groups open. This is not a percentage of source code implemented. Reuse each successful lab result when its inputs and entry points have not changed; do not count one successful APK proof for an unrelated route or signer.
