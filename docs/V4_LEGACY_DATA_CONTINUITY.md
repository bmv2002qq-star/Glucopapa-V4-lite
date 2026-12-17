# Legacy data continuity: CORE 1002 → one V4 Lite APK

This is a migration audit, not permission to remove apps, access personal data or assume a transfer. The exact owner-signed release has not been tested.

| Data | Verified scope | Boundary at first release |
|---|---|---|
| Historical CORE journal and meal/injection link used by M01 | [Android 16 lab upgrade](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49510068926) kept the installation and reopened the exact linked synthetic fact after replacing CORE in place. The separate M01 fixture was left installed. | This is not an import of an independent M01 database. Verify the same facts/links on the exact signed candidate; leave the existing companion intact. |
| M02 catalogue and plan | Prior laboratory exercises demonstrated a separate encrypted export and explicit import into an empty destination, preserving card provenance/versions, fractional quantity and unknown versus zero. | In-place CORE APK update does not copy private M02 files. Use only validated explicit import; do not automatically replace nonempty CORE data. |
| M03 confirmed injections vs pending attempts | Existing confirmed facts in historical CORE were exercised by synthetic journal upgrade; a laboratory M03 pending attempt was retained in the original companion. | A pending attempt is not a confirmed injection and must not be promoted to the unified journal. No migration of independent owner M03 state is claimed. |

Install a verified, correctly signed successor over CORE without uninstalling, then compare the journal and user state against the scoped pre-update snapshot. In-app module updates and companion data transfer are separate checks. Signer fingerprints establish application identity, not migration of any private storage.

## Minimal owner-device evidence once the exact APK is ready

Only after the owner authorizes acceptance on the exact signed successor, compare the following locally. Do not send exports, screenshots, names, serials, dates of events, contents of any drafts, or medical facts into public CI. An absent companion or absence of existing sample state is **not applicable**, not a preservation PASS for that state.

1. Before the update, record which CORE and companion packages are present and assert the expected original CORE certificate and increasing successor version against the separately approved artifacts. For installed companions keep a local before/after equality check of package identity, signing certificate, version and first installation time, without collecting the journal payload.
2. Update only CORE in place. Reopen an existing confirmed linked pair in CORE, compare equality and links locally, and note only pass/fail. Do not uninstall apps or use restore as a substitute for update continuity.
3. Where M02 already has an own card and current draft, confirm exact prior card/draft versions are still visible in original M02. This does not require importing them. Separately validate any requested import with the existing explicit encrypted transfer, and refuse to overwrite a nonempty destination.
4. Where an old M03 attempt exists, confirm it remains pending in original M03 and has not become a new confirmed CORE fact. Do not complete, cancel, delete or copy it during acceptance.
5. Report only status by check and, if helpful, counts. Distinguish an absent witness from a failed check. Test signed module update/rollback separately from APK upgrade and companion inspection. No test of the actual owner installation has yet been performed.
