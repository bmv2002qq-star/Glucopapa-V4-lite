# Q27: where to read the CORE journal for export

Approved requirement: keep a rolling 24-hour interval separate from calendar-day reports, preserve one journal snapshot and do not delete history after export. Archived cumulative A07 contains an autonomous export contract and tests; its integration gate does not certify the precise production file schemas, Android hookup or six-month transfer.

Current CORE source: [WorkingJournalReader](../core/working/java/org/glukopapa/v4/lite/working/WorkingJournalReader.java). Reuse `ReadScope(profile, epoch)`, the correction-aware `changeHead`, and `page(scope, fixed Query, continuation)`. Validate the same profile/epoch, fact revision and correction sequence before accepting **every** page and before finalizing output. Keep partial bytes private, never label a partial export as complete. An empty page with a continuation is not the end. A stale or damaged page is a failed snapshot, not a reason to switch to the latest revision mid-export.

A query supports up to 50 visible facts and a duration of up to 93 days. A rolling 24-hour range is feasible through the existing reader. A six-month export cannot use one such query; it would need contiguous non-overlapping ranges tied to the same snapshot or a separately proven long reader. Its completeness cannot be inferred from the journal totals cap or the visible screen/filters. Do not include untrusted CGM and do not convert missing values to zero.

Keep the working encrypted journal backup separate. Until the approved external names, fields and encodings are recovered, no substitute CSV/JSONL schema is enabled and no patient record is exported in QA.

## Evidence to reuse

- [Java read cut](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49922420315): no partial result when revision changes, a duplicate appears, a bound is reached, or I/O fails.
- [Android 16 real SQLite fixture](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49923032288): a correction invalidated the previous continuation without advancing the factual head. Fresh reading returned the corrected snapshot. This is a synthetic test, not file export.
- [Rolling 24 hours](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49926257001): half-open interval to the exact cutoff, distinct from calendar days across both clock changes. This is an isolated report-domain change, not an APK route.

Do not repeat these same checks on unchanged code. A future integration check should exercise the exact Android export action, approved format, snapshot identity and completeness of the resulting file. Present coverage explicitly; never use this report path as restore or encrypted backup.
