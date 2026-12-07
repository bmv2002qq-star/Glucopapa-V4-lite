package org.glukopapa.v4.lite.working;
public final class WorkInjectionEntryActivity extends WorkEntryActivity {
 protected WorkingFactProposalClient.Kind kind() { return WorkingFactProposalClient.Kind.INJECTION; }
 protected String corePin() { return EntryCorePin.SHA; }
}
