# V4 Lite LOW / HIGH evidence audit — 2026-12-16

This is a source audit, not treatment guidance or authorization to enable calculations. It changes no app code. The release criteria still require independent expected outputs and verification of the final integrated path.

| Evidence | What can be carried forward | What it does not establish |
|---|---|---|
| [V3 care workflow and tests](https://github.com/bmv2002qq-star/Glucopapa/tree/2151fbbf2b40ac6eca4f5b02c2ba355c4e9a75f8/tools): care_workflow_v025.js, test_care_workflow_v025.js, export_cases_v025.js | Synthetic fixtures and regression coverage for the prior workflow | The case export calls the implementation under review; its outputs cannot be the independent acceptance oracle. |
| [V4 static LoopKit check](../tests/m04-loopkit-reference/README.md) and [analytical Gamma comparison](../tests/m04-gamma-reference/README.md) | Independent comparisons for individual static Q14 components, with separate time conventions | Full LOW path, adaptive model, real input provenance or Android integration. |
| [V4 static OpenAPS check](../tests/m05-openaps-reference/README.md) | A reusable independent comparison for one Q07 static component | Full HIGH path; agreement at whole-minute points does not cover fractional timestamps or non-finite inputs. |
| V4 CORE: CoreLowReferenceActivity / CoreHighContextActivity | Existing read-only food reference and saved-context screens | Neither screen verifies an integrated calculation path. |

No accepted independent end-to-end LOW or HIGH expectations were identified in the examined materials. Preserve the successful narrower evidence without rerunning unchanged cases. Keep recommendations off until independently reviewed inputs and expected outputs exist for the agreed routes, including missing/stale inputs, boundary and unit handling, and the final APK; verify their integration with synthetic, non-personal records. Do not treat catalogue reference estimates or the unapproved web archive as trusted inputs.

## HIGH context: invalidate a delayed pre-restore display

This is integration hardening for the approved HIGH workflow, not a mathematical change or another owner approval. [Isolated Android 16 race proof](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/50066206086) checks that the production publication fence rejects a delayed result when restore starts or ends, does not publish during restore, and permits a freshly captured result. [Ordinary CORE Android 16 smoke](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/50069945439) verifies compilation of the exact production source, opening HIGH with a saved synthetic context and opening then cancelling restore with the journal unchanged. It did not force the full Android UI race during a real restore. Both tests use disposable fixtures, not owner settings or medication calculations. The candidate keeps exact tested HIGH/restore blobs; the independent Q17 patch is on distinct files. No scope or dosing change.
