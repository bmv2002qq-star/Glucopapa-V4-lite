package org.glukopapa.v4.lite.working;

/** QA refusal near the end of the real restore transaction. */
public final class LedgerLateReceiptRollbackInstrument extends LedgerRollbackInstrument {
    @Override protected boolean lateReceipt() { return true; }
}
