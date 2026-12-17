# In-app update coverage — V4 Lite, 16 Dec 2026
Audited source: `884f51e3db9a93ec1416a96c54a5d5c31a6a7870`. This is an inventory, not a release or medical approval.

| Scope | Current single-CORE behavior |
|---|---|
| Settings → Modules | Opens the [plan-summary manager](../core/working/app/org/glukopapa/v4/lite/working/PlanSummaryModuleActivity.java). The [verifier](../core/working/app/org/glukopapa/v4/lite/working/Program.java) accepts exactly one signed preview envelope type: PLAN, format 1, capability 1, compatible CORE API. A bounded test interpreter emits a conditional summary, not a dose. |
| Journal, plate/catalogue, factual injection entry | Native CORE screens or historical companion implementations. They are not independently updatable via the PLAN manager. |
| LOW/HIGH, M04/M05/M06, CGM and Q17 | Existing screens, read-only views or isolated research contracts do not register an in-app update type here. Historical companion APK checks are a separate path, not proof of in-app replacement. |

[Android 16 test](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49901789834) proves rollback on one installation and preservation of one synthetic own-catalogue card under that mechanism. It does not certify missing module types or production trust. Never route an unrelated package to PLAN or advance its version floor. Reuse confirmed Android and storage results for unchanged behavior. Any additional independently updatable type needs its already approved contract mapped to a separate trust and data boundary, and its own update/rollback evidence. No clinical logic is enabled by this audit.

## Boundary review — 17 December

The current acceptance requires in-app signed package replacement and rollback without replacing CORE or losing data. The separately installed Android APK companion IDs in the older public regulation are not in-app package identifiers. The public M01, M02 and M03 inventories describe existing domain/API behavior (journal projection, food plan, and factual injection entry) but do not supply accepted `.gpmodule` payload/entry contracts. Those inventories are donor evidence for native behavior only. No independently updatable non-PLAN in-app type is evidenced here. Do not repurpose the PLAN type, attach a companion APK as a module, or grant an update package permission to write facts or perform medical calculations.

[Combined Android 16 proof](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/50002416133) confirms linked journal records, a non-default setting, a versioned own card, and its draft together across test-signed PLAN update and rollback on the same installed APK. This proves PLAN continuity, not coverage, runtime replacement, or trust for M01/M02/M03. For each next existing approved type, first recover its exact package ID, schema and compatibility, constrained entry and permissions, and signed provenance. Then re-use the verified CORE interfaces and existing rollback checks without changing ledger/storage ownership. No additional type or trust key was created by this review.
