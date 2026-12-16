import org.glukopapa.v4.lite.journal.JournalReport;
import org.glukopapa.v4.lite.journal.JournalReport.*;
import java.time.Instant;
import java.time.Duration;
import java.time.ZoneId;
import java.time.LocalDate;
import java.util.*;

public final class JournalRollingWindowTest {
    static void need(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    static Fact fact(String id,Instant at){return new Fact(id,"synthetic",1,at,State.CONFIRMED,new Meal(null));}
    static List<String> ids(Period p,List<Fact> rows){
        return JournalReport.create("synthetic",p,new Coverage(true,true,History.NOT_PROVEN),rows)
            .rows().stream().map(Fact::id).toList();
    }
    public static void main(String[] args){
        var zone=ZoneId.of("Europe/London");
        var spring=Period.days(LocalDate.of(2026,3,29),LocalDate.of(2026,3,30),zone);
        var fall=Period.days(LocalDate.of(2026,10,25),LocalDate.of(2026,10,26),zone);
        var a=Period.last24Hours(spring.end());
        var b=Period.last24Hours(fall.end());
        need(Duration.between(a.start(),a.end()).equals(Duration.ofHours(24)) &&
             Duration.between(b.start(),b.end()).equals(Duration.ofHours(24)),"fixed elapsed duration");
        need(a.start().equals(spring.start().minusSeconds(3600)) &&
             b.start().equals(fall.start().plusSeconds(3600)),"not calendar day across DST");
        var facts=List.of(fact("before",a.start().minusNanos(1)),fact("exact-start",a.start()),
                          fact("local-day",spring.start()),fact("cutoff-exclusive",a.end()));
        need(ids(a,facts).equals(List.of("exact-start","local-day")),"rolling half-open range");
        need(ids(spring,facts).equals(List.of("local-day")),"calendar and rolling reports differ");
        var cut=Instant.parse("2026-12-17T11:45:30Z");
        need(Period.last24Hours(cut).end().equals(cut),"cutoff not rounded to midnight");
        System.out.println("V4 Q27 ROLLING WINDOW PASS: both DST crossings, exact half-open bounds and arbitrary cutoff");
    }
}
