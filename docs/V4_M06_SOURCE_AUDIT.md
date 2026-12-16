# Q17/M06: source and evidence boundary, 16 December 2026

Runtime checkpoint: `9d54bebe8a464a591df73b54e488bcd427c0305a`. This is an inventory, not a dosing specification.

| Source | Reusable evidence | Not established |
|---|---|---|
| [V3 QA12–QA13, exact source and results](https://github.com/bmv2002qq-star/Glucopapa/blob/d996155a779ae1cea3fff5d79f7422cfdc23eb97/docs/v3/q17-qa12-13/REPORT.md) | Read-only context and recovery tests; 204 applicable API/test combinations, including evidence reused from prior unchanged tests. | Clinical math, independent dose expectations, or a running owner M06. |
| [V3 Q17 edit-context branch](https://github.com/bmv2002qq-star/Glucopapa/tree/28b5e78b7fb593318b0d83a305ee8be3e71fe460) | Separate audit route for recovery/edit context. | Not evidence of the calculation engine. |
| [V4 native Q17 review](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/blob/9d54bebe8a464a591df73b54e488bcd427c0305a/core/working/app/org/glukopapa/v4/lite/working/CoreMealWorkflowActivity.java) | Reads the nonempty saved plan, validates the exact profile epoch, revision and digest again, shows composition and provides a distinct factual food-recording action. | No dose output or active timer. Plan review does not write an injection. |

Keep the confirmed factual recorder, read-only review, and any later research calculator separate. Do not copy QA HTML data, treat an unchanged source recovery as a new validation, or substitute HIGH for M06. To close the calculation gate, bring a versioned full specification with fixed units and rounding, independent expected results for both normal and refusal cases, and acceptance of the exact integration. Until then retain the explicit unavailable state for dose and timer. No new calculation model or medical defaults were added by this checkpoint.
