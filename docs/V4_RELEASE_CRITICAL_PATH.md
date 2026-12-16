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

Branch `migration/public-v4-private-release-preparation` combines byte-stable unsigned packaging and the independently reviewed existing-CORE signing wrapper. There is no CORE or module runtime source change relative to `b92f5c1a61ff63609adb5a576dc5bc35dc0fa207`. [Two public unsigned packages matched](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49914841497) on the same inputs; no private catalogue or keys were used by that job. The local credential-source tests used inert bytes only. For any actual private build, freeze an exact artifact, compare its approved digest before signing, and check its signed payload afterwards. This branch is not release approval and does not publish an APK.
