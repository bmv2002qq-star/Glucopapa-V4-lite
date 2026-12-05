package org.glukopapa.v4.lite.g0.m01;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import org.glukopapa.v4.lite.journal.JournalReport.*;
final class TypedJournalProof {
    static String run(Context c,String meal,String injection){
        var period=new Period(Instant.parse("2025-12-31T00:00:00Z"),Instant.parse("2026-01-02T00:00:00Z"));
        var s=TypedJournalClient.read(c,period);var r=s.report();
        if(s.revision()!=2||s.epoch()!=0||r.rows().size()!=2||
           !r.rows().stream().map(Fact::id).collect(java.util.stream.Collectors.toSet()).equals(java.util.Set.of(meal,injection))||
           !meal.equals(s.links().get(injection))||r.carbsG().knownSum()!=null||r.carbsG().unknownCount()!=1||
           r.rapidUnits().knownSum().compareTo(BigDecimal.ONE)!=0||r.basalUnits().knownSum()!=null||
           r.coverage().history()!=History.NOT_PROVEN)throw new IllegalStateException("Typed projection mismatch");
        // Same-signer journal must still not access the recording port.
        Bundle request=new Bundle();request.putByteArray("packet",new byte[]{0});
        try{
            c.getContentResolver().call(Uri.parse("content://org.glukopapa.v4.lite.g0.core.typed"),"exchange-v1",null,request);
            throw new IllegalStateException("M01 write endpoint accepted");
        }catch(SecurityException expected){}
        return "2 linked facts; unknown total preserved; writer denied";
    }
}
