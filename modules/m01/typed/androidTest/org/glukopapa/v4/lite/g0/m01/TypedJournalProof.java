package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import org.glukopapa.v4.lite.journal.JournalReport.*;
final class TypedJournalProof {
    static String corrected(Context c,String meal,String injection){
        var period=new Period(Instant.parse("2025-12-31T00:00:00Z"),Instant.parse("2026-01-02T00:00:00Z"));
        var s=TypedJournalClient.read(c,period);var r=s.report();
        var m=r.rows().stream().filter(f->f.id().equals(meal)).findFirst().orElseThrow();
        var i=r.rows().stream().filter(f->f.id().equals(injection)).findFirst().orElseThrow();
        if(s.revision()!=7||r.rows().size()!=5||m.version()!=2||m.state()!=State.VOIDED||
            i.version()!=2||i.state()!=State.CONFIRMED||r.carbsG().knownSum()!=null||r.carbsG().unknownCount()!=0||
            r.rapidUnits().knownSum().compareTo(new BigDecimal("2"))!=0||s.links().containsKey(injection)||
            r.validCgmCount()!=1||r.uncertainCgmCount()!=2)throw new IllegalStateException("Corrected journal mismatch");
        try(var ignored=c.getContentResolver().query(Uri.parse("content://org.glukopapa.v4.lite.g0.core.typedjournal/snapshot"),null,null,null,null)){
            throw new AssertionError("Legacy journal returned corrected facts without state");
        }catch(IllegalStateException expected){}
        var screen=JournalDisplay.render(s,java.time.ZoneOffset.UTC);
        if(screen.rows().size()!=5||screen.rows().stream().filter(JournalDisplay.Line::voided).count()!=1||
            !screen.rows().stream().anyMatch(x->x.text().contains("АННУЛИРОВАНО"))||
            !screen.header().contains("Полнота реальной истории не подтверждена"))
            throw new IllegalStateException("Display projection mismatch");
        return "5 rows; VOIDED excluded from totals; replacement counted once; legacy denied";
    }
    static String run(Context c,String meal,String injection){
        var period=new Period(Instant.parse("2025-12-31T00:00:00Z"),Instant.parse("2026-01-02T00:00:00Z"));
        var s=TypedJournalClient.read(c,period);var r=s.report();
        if(s.revision()!=5||s.epoch()!=0||r.rows().size()!=5||
           !r.rows().stream().filter(f->!(f.payload() instanceof Cgm)).map(Fact::id).collect(java.util.stream.Collectors.toSet()).equals(java.util.Set.of(meal,injection))||
           !meal.equals(s.links().get(injection))||r.carbsG().knownSum()!=null||r.carbsG().unknownCount()!=1||
           r.rapidUnits().knownSum().compareTo(BigDecimal.ONE)!=0||r.basalUnits().knownSum()!=null||
           r.coverage().history()!=History.NOT_PROVEN||r.validCgmCount()!=1||r.uncertainCgmCount()!=2||s.sources().size()!=3)throw new IllegalStateException("Typed projection mismatch");
        long valid=r.rows().stream().filter(f->f.payload() instanceof Cgm g&&g.quality()==Quality.VALID&&g.displayValue().compareTo(BigDecimal.TEN)==0).count();
        if(valid!=1||r.rows().stream().anyMatch(f->f.payload() instanceof Cgm g&&g.quality()!=Quality.VALID&&g.displayValue()!=null))
            throw new IllegalStateException("CGM quality mismatch");
        // Same-signer journal must still not access the recording port.
        Bundle request=new Bundle();request.putByteArray("packet",new byte[]{0});
        try{
            c.getContentResolver().call(Uri.parse("content://org.glukopapa.v4.lite.g0.core.typed"),"exchange-v1",null,request);
            throw new IllegalStateException("M01 write endpoint accepted");
        }catch(SecurityException expected){}
        return "5 unified records; linked facts; CGM quality preserved; writer denied";
    }
}
