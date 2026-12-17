# V4 Lite: three release gates
Updated 17 Dec 2026. This checklist does not authorize signing, installing or changing a production profile.

1. **Trust and the exact one-APK release.** Rebuild after the release module identity is independently confirmed. Use the original CORE Android signer, verify package/version and byte correspondence to the approved unsigned payload. Do not replace the owner key or reuse a disposable-signed package.
2. **Data continuity on Android 16.** On the exact signed candidate, verify in-place upgrade against the approved baseline, then separately verify signed module update and rollback on the unchanged installation. Compare journal/linked facts, settings, catalogue, versioned draft links and other applicable user state. Keep synthetic failure scenarios isolated and never uninstall an owner's existing app as a test.
3. **Trusted data and clinical gates.** Independently verify live CGM origin/completeness and the approved LOW/HIGH/M06 expected outputs, and verify their integration with the final app. Keep unvalidated values out of care workflows. A web archive or reference catalogue is not that evidence.

Already verified on disposable Android 16 installations, not to repeat unless their code or contract changes:
- [Settings: export entry](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49899503268) and [restoration entry with cancel](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49900019725); these are navigation checks.
- [Own card preserved](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49901789834) and [draft link remains on version 1 while catalogue keeps version 2](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49907879681) after module rollback and restart.
- [Unsupported signed module type refused; valid same version still accepted](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49904141470).
- [Untrusted web history isolated](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49896755258).
- [Settings-persistence PASS](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49909048033): UTC view and preference revision survived signed test module rollback, with no sensor or journal change.

## Private release preparation

Branch `migration/public-v4-private-release-preparation` combines byte-stable unsigned packaging and the independently reviewed existing-CORE signing wrapper. The unsigned-build baseline `b92f5c1a61ff63609adb5a576dc5bc35dc0fa207` predates the Q17 runtime changes in `9a7e6e6fbe32f45a9f756c41cda47a6e6c0a0003`. The earlier unsigned package is not the current candidate; build again after the owner trust inputs are confirmed. See the [Q17 acceptance delta](V4_Q17_SESSION_ACCEPTANCE_DELTA.md). [Two public unsigned packages matched](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49914841497) on the same inputs; no private catalogue or keys were used by that job. The local credential-source tests used inert bytes only. For any actual private build, freeze an exact artifact, compare its approved digest before signing, and check its signed payload afterwards. This branch is not release approval and does not publish an APK.

## Remaining Q17 boundary

The prep branch has tested native review, cancelled-attempt rejection, and stable meal operation identity. [Isolated Android 16 read proof](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49993389669) additionally distinguished zero, one, and multiple current-session facts and rejected an unrelated same-time fact, a stale snapshot, and a missing profile without modifying ledger records. That read adapter is not linked to the prep APK UI. The approved layout contains no separate read-only action for opening a saved journal record from the session; do not replace a write, confirmation or correction control to simulate it. The session/fact relation can be verified through approved journal navigation without claiming a new shortcut or full Q17 acceptance.

## Four populated domains in one module update cycle

[Android 16/API 36](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/50002416133) passed on `9e9ddedbb8a89d2909c51ec9e79ae5bce110479e`, which differs from `586256fb01c9608cf6828dacd6c5c194d70115e2` only by an isolated workflow. One synthetic, unchanged installation kept linked confirmed journal facts, a non-default setting, an own catalogue card at version 2, and a draft pinned to version 1 through signed PLAN v1 → v2, restart, rollback to v1 and restart. Installation digest and first installation time stayed unchanged. The run used disposable lab keys and does not replace exact owner-signed acceptance or establish coverage for other module types.
