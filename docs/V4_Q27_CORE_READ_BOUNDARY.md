# Q27: where to read the CORE journal for export

Approved requirement: keep a rolling 24-hour interval separate from calendar-day reports, preserve one journal snapshot and do not delete history after export. Archived cumulative A07 contains an autonomous export contract and tests; its integration gate does not certify the precise production file schemas, Android hookup or six-month transfer.

Current CORE source: [WorkingJournalReader](../core/working/java/org/glukopapa/v4/lite/working/WorkingJournalReader.java). Reuse `ReadScope(profile, epoch)`, the correction-aware `changeHead`, and `page(scope, fixed Query, continuation)`. Validate the same profile/epoch, fact revision and correction sequence before accepting **every** page and before finalizing output. Keep partial bytes private, never label a partial export as complete. An empty page with a continuation is not the end. A stale or damaged page is a failed snapshot, not a reason to switch to the latest revision mid-export.

A query supports up to 50 visible facts and a duration of up to 93 days. A rolling 24-hour range is feasible through the existing reader. A six-month export cannot use one such query; it would need contiguous non-overlapping ranges tied to the same snapshot or a separately proven long reader. Its completeness cannot be inferred from the journal totals cap or the visible screen/filters. Do not include untrusted CGM and do not convert missing values to zero.

Keep the working encrypted journal backup separate. Until the approved external names, fields and encodings are recovered, no substitute CSV/JSONL schema is enabled and no patient record is exported in QA.
