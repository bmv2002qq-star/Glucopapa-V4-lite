package org.glukopapa.v4.lite.m01;

/** The profile selector is not a credential: CORE validates installation, owner grant and epoch. */
public final class WorkJournalActivity extends WorkingJournalActivity {
    @Override Pairing pairing() {
        return new Pairing(new WorkingJournalClient.Endpoint("org.glukopapa.v4.lite.core.journal",
            "org.glukopapa.v4.lite.core",WorkPairPins.CORE),"local-owner");
    }
}
