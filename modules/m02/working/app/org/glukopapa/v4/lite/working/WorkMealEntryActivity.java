package org.glukopapa.v4.lite.working;
public final class WorkMealEntryActivity extends WorkEntryActivity {
 protected WorkingFactProposalClient.Kind kind() { return WorkingFactProposalClient.Kind.MEAL; }
 protected String corePin() { return EntryCorePin.SHA; }
}
