package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
final class JournalIpcProof {
    static String run(Context c) {
        var resolver=c.getContentResolver();
        var view=JournalIpcClient.load(resolver);
        if(!view.fresh() || view.facts().size()!=501 || view.stamp().revision()!=4 ||
           view.facts().containsKey("other") || view.facts().containsKey("hidden") ||
           !view.facts().containsKey("tail")) throw new IllegalStateException("Projection mismatch");
        var first=JournalIpcClient.read(resolver,null);
        if(first.changes().size()!=200 || first.transferComplete()) throw new IllegalStateException("Page size");
        JournalIpcClient.read(resolver,first.nextCursor());
        try {
            JournalIpcClient.read(resolver,first.nextCursor());
            throw new IllegalStateException("Cursor replay allowed");
        } catch(IllegalArgumentException expected) {}
        return "501";
    }
}
