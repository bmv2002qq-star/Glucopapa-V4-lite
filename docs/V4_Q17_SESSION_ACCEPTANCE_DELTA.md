# Q17 session and CORE receipt: remaining acceptance

Scope: TZ-3 revision 3, 05B–05C. This document does not enable dose calculation, start a timer, change the APK, or close 05A.

## Reuse

- [V4 Android 16](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49537658526) tested a checked plan context, explicit factual entry and cancellation. It preserves separate values for planned and actually eaten portions. The checked `CoreMealWorkflowActivity`, `PlanFactContext`, and `CoreLocalMealActivity` files are byte-identical at working source b92f5c1.
- [V4 explicit fact link](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49541392124) and [stale-link rejection](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49543676054) cover explicit meal selection rather than nearest-time matching. They do not provide a multi-stage session.
- [V3 mechanical reference](https://github.com/bmv2002qq-star/Glucopapa/actions/runs/45364954593) covers native-only, transactional session/fact writes and exactly-once counting in technical QA. Use it as a test reference, not a Kotlin/DB graft, device permission grant, or proof of complete UI.

## Missing slice and acceptance on Android 16

The current payload labels a source plan by epoch, revision and digest. Its pending fact operation has a stable key; neither is a Q17 session ID spanning stages. Do not reinterpret or rewrite legacy keys as session IDs.

1. An explicit handoff of a saved plan creates or reopens a single session bound to that exact plan identity. Before any factual confirmation, interruption and restart must not create a journal fact or grant write permission. An unsaved or changed context must not silently replace the binding.
2. Use the existing CORE fact writer and receipt readback for an explicit already-occurred test action. After a commit with a lost reply, reopen and resolve the same operation to the same receipt and fact, without issuing a new write. Before a commit, require fresh explicit confirmation; an absent receipt after a restore or profile/epoch change is not proof the action did not happen.
3. Verify the exact session/receipt relationship in the journal after restart. Use two synthetic facts with identical timestamps as a negative control: only the explicitly chosen fact belongs to the new session. Existing unrelated facts remain unchanged.
4. Check cancellation and stale context at the relevant boundaries: no accidental fact, no automatic matching, no duplicate; confirmed prior facts are never removed by cancelling a later step.

The requirement does not prescribe an ID encoding, receipt count/format, or a new DB schema. Use synthetic fixtures only. A successful partial proof does not validate LOW/HIGH/M06, establish a timer, or close the full five-stage Q17 flow.

## Partial Android evidence

[Android 16 run 49956365089](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49956365089) at `05a810a73c67d625781691f74411e34b2994eb4d` compiled the existing CORE ledger/writer into an isolated instrumentation APK. It seeded two distinct same-time meal requests and reopened SQLite. Attribution refused the alternate committed receipt and a missing request, recovered the exact receipt twice and left both facts and head unchanged. This is not process-death recovery, a session store or wiring into the owner app. Do not rerun this unchanged receipt case as a substitute for session persistence.

## User-entry proof

[Android 16 run 49973207530](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49973207530) at `5c210df33fd06e432d87b866d1f6b7bfd282634c`: fixed the stale prior review blocking a newer verified plan. The ordinary disposable APK verified explicit reopening, durable cancellation, a fresh review for edited plan, retained draft and empty journal. Only the two byte-identical application files were promoted to release prep. Exact session-to-factual-operation attachment remains open; this proof does not change recording authority, enable computation/timer or sign an owner APK. Unsigned CORE 1029 predates this source and is not its APK.


## Stale pending meal retry

[Android 16 native Q17 proof](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49981424488), exact `401f41ec4467972011295992e3c31c057774b082`: the disposable fixture seeds an otherwise valid Q17 attempt with an absent journal receipt. Retry is offered while the exact saved review is current. After explicit cancellation and process restart, the independent native meal entry no longer offers retry and the journal remains empty. This tests cancellation with synthetic state, not historical session-to-committed-fact linkage, production signing, or dose behavior. The candidate reuses the exact two tested runtime source blobs; the test workflow stays out of the preparation branch.

## Durable manual meal operation

[Android 16 native receipt proof](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49985268336), exact `b03bf64fa0527adb7a198171e2074625aa290fba`: normal Q17 meal entry explicitly confirms one synthetic meal. After process restart the pending view finds the saved operation rather than repeating it. After clearing the pending view, the ledger still contains exactly the same one durable request containing the session and operation identifiers. The ledger and archive schemas, legacy/manual IDs, and dose rules were not changed. This does not verify navigation from a session to an already recorded journal entry after clearing pending state, a full multi-stage Q17 flow, or personal acceptance. The test workflow remains isolated.

## Exact native journal review after clearing the form

[Android 16, run 50010742529](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/50010742529) at `2c8611e5b14c903631ea2e55f033797eeefbbe01`: only a test workflow differs from prep `82cd340be300f54b74a11c35a0f40946e3691e9a`. After manual Q17 confirmation, restart and pending-form clearance, the existing journal opened the exact confirmed meal and an independent same-size meal as separate details. The fixture compared fact and profile state before and after viewing: no duplicate and no changed fact. This is native, synthetic 05B/05C evidence for the meal receipt and existing journal route. It does not add a session shortcut, prove all Q17 stages or injection, authorize any dose or timer, or replace acceptance on the exact owner APK.

## Admission guard for an unavailable saved review

[Android 16 native proof](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/50066096862) at `f6a40cc2a3bb249ff0350d76df6e812b69aca1fd`: ordinary synthetic plan review allows the existing factual action when its saved review is current; after restart, a fixture-only valid tuple from a future epoch permits read-only review but leaves the factual action disabled, with the persisted tuple unchanged and no pending attempt. Reused the exact tested `CoreMealWorkflowActivity` source, leaving the test workflow isolated. This does not implement dose calculation, a timer, or full M06 acceptance.
