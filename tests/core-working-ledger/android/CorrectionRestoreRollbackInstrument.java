package org.glukopapa.v4.lite.working;

/** Only the late-failure case. The proven V2 happy-path workflow is not rerun. */
public final class CorrectionRestoreRollbackInstrument extends CorrectionRestoreInstrument {
    @Override protected boolean rollbackProbe(){return true;}
}
