# In-app update coverage — V4 Lite, 16 Dec 2026
Audited source: `884f51e3db9a93ec1416a96c54a5d5c31a6a7870`. This is an inventory, not a release or medical approval.

| Scope | Current single-CORE behavior |
|---|---|
| Settings → Modules | Opens the [plan-summary manager](../core/working/app/org/glukopapa/v4/lite/working/PlanSummaryModuleActivity.java). The [verifier](../core/working/app/org/glukopapa/v4/lite/working/Program.java) accepts exactly one signed preview envelope type: PLAN, format 1, capability 1, compatible CORE API. A bounded test interpreter emits a conditional summary, not a dose. |
| Journal, plate/catalogue, factual injection entry | Native CORE screens or historical companion implementations. They are not independently updatable via the PLAN manager. |
| LOW/HIGH, M04/M05/M06, CGM and Q17 | Existing screens, read-only views or isolated research contracts do not register an in-app update type here. Historical companion APK checks are a separate path, not proof of in-app replacement. |

[Android 16 test](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49901789834) proves rollback on one installation and preservation of one synthetic own-catalogue card under that mechanism. It does not certify missing module types or production trust. Never route an unrelated package to PLAN or advance its version floor. Reuse confirmed Android and storage results for unchanged behavior. Any additional independently updatable type needs its already approved contract mapped to a separate trust and data boundary, and its own update/rollback evidence. No clinical logic is enabled by this audit.
