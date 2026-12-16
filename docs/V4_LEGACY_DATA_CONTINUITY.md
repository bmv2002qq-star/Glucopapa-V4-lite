# Legacy data continuity: CORE 1002 → one V4 Lite APK

This is a migration audit, not permission to remove apps, access personal data or assume a transfer. The exact owner-signed release has not been tested.

| Data | Verified scope | Boundary at first release |
|---|---|---|
| Historical CORE journal and meal/injection link used by M01 | [Android 16 lab upgrade](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49510068926) kept the installation and reopened the exact linked synthetic fact after replacing CORE in place. The separate M01 fixture was left installed. | This is not an import of an independent M01 database. Verify the same facts/links on the exact signed candidate; leave the existing companion intact. |
| M02 catalogue and plan | Prior laboratory exercises demonstrated a separate encrypted export and explicit import into an empty destination, preserving card provenance/versions, fractional quantity and unknown versus zero. | In-place CORE APK update does not copy private M02 files. Use only validated explicit import; do not automatically replace nonempty CORE data. |
| M03 confirmed injections vs pending attempts | Existing confirmed facts in historical CORE were exercised by synthetic journal upgrade; a laboratory M03 pending attempt was retained in the original companion. | A pending attempt is not a confirmed injection and must not be promoted to the unified journal. No migration of independent owner M03 state is claimed. |

Install a verified, correctly signed successor over CORE without uninstalling, then compare the journal and user state against the scoped pre-update snapshot. In-app module updates and companion data transfer are separate checks. Signer fingerprints establish application identity, not migration of any private storage.
