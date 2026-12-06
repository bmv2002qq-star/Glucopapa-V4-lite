package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import java.time.Instant;
import java.math.BigDecimal;
import org.glukopapa.v4.lite.journal.JournalReport.*;
final class UiRecordJournalProof{
    static String run(Context c,String meal,String injection,long expectedRevision,boolean exactOnly){
        var s=TypedJournalClient.read(c,new Period(Instant.parse("2025-12-31T00:00:00Z"),Instant.parse("2026-01-02T00:00:00Z")));
        var m=s.report().rows().stream().filter(f->f.id().equals(meal)).findFirst().orElseThrow();
        var i=s.report().rows().stream().filter(f->f.id().equals(injection)).findFirst().orElseThrow();
        if(s.revision()!=expectedRevision||(exactOnly&&s.report().rows().size()!=2)||m.version()!=1||i.version()!=1||m.state()!=State.CONFIRMED||i.state()!=State.CONFIRMED||
            !(m.payload() instanceof Meal a)||a.carbsG().compareTo(new BigDecimal("0.2"))!=0||
            !(i.payload() instanceof Injection b)||b.recordedUnits().compareTo(BigDecimal.ONE)!=0||
            !meal.equals(s.links().get(injection)))throw new IllegalStateException("UI recording journal mismatch");
        return "two UI facts, one each, linked, revision "+expectedRevision;
    }
}
