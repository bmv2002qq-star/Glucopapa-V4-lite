# V4 Lite readiness recheck — 17 Dec 2026

[Original rubric](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/blob/2e6194ca161b0b5d253128e6a3c161aec619be5f/docs/owner-release-gates.md): **15 of 32 technical checks (47%, delta 0), 0 of 8 groups closed, personal acceptance 0 of 11. No signed owner APK.**

| Group | Score | Why the new evidence does not close the next criterion |
|---|---:|---|
| Trusted CGM | 2/4 | Archived synthetic xDrip isolation does not authenticate real sensor readings or their numeric history. |
| Medical calculations | 0/4 | Manual setting storage and tests of isolated components are not reviewed end-to-end reference outputs. |
| Q04 catalogue/menu | 2/4 | Own-card and exact plan-link retention pass. Reference-only data do not establish source, units and reuse rights for the whole in-scope catalogue/menu. |
| Full Q17 flow | 2/4 | Saved draft and factual record controls do not complete the entire agreed workflow or its missing-input paths. |
| Module update/rollback | 3/4 | Data preservation and rejection checks pass with disposable keys. No exact owner APK has the separately approved update trust. |
| Owner data continuity | 2/4 | Original certificate fingerprints are confirmed, but this says nothing about an actual owner in-place upgrade or separate companion transfer. |
| One separately signed APK | 3/4 | Single keyless build is reproducible in the measured configuration; the candidate has not passed actual private signing with the original CORE key. |
| Exact APK acceptance | 1/4 | Green Settings, journal and Q27 fixture checks do not cover every required screen on the exact installable owner APK. |

Keep the existing proofs without reruns for unchanged paths. The useful next evidence is a privately verified, exact signed build and owner migration, trusted CGM evidence, requirement-complete Q04/Q17 and export, and independently reviewed calculation references. A temporary signature or static inspection alone does not close a release criterion.
