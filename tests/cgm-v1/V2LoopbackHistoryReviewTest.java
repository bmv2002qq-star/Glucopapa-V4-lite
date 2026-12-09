import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glukopapa.v4.lite.cgm.*;
import static org.glukopapa.v4.lite.cgm.XdripSgvAdapter.*;

public final class V2LoopbackHistoryReviewTest{
    static final Instant NOW=Instant.parse("2026-01-01T12:00:00Z"), ANCHOR=NOW.minusSeconds(20);
    static final Clock CLOCK=Clock.fixed(NOW,ZoneOffset.UTC);
    static final CgmIntake IN=new CgmIntake(Duration.ZERO);
    static final HistoryAnchor GOOD=new HistoryAnchor(ANCHOR,NOW.minusSeconds(5),new BigDecimal("142.5"));
    static int checks;
    static void check(boolean result,String caseName){
        if(!result)throw new AssertionError(caseName);
        checks++;
    }
    static String row(Instant time,int value,String trend){
        return "{\"date\":"+time.toEpochMilli()+",\"sgv\":"+value+",\"direction\":\""+trend+"\"}";
    }
    static String withWireFields(String row,String type,String stamp){
        return row.substring(0,row.length()-1)+",\"type\":\""+type+"\",\"dateString\":\""+stamp+"\"}";
    }
    static String json(String... rows){return "["+String.join(",",rows)+"]";}
    static HistoryReview read(HistoryAnchor anchor)throws Exception{
        return XdripHttpReader.readHistoryV2("synthetic-review",anchor,CLOCK,IN);
    }
    public static void main(String[] args)throws Exception{
        var reply=new AtomicReference<>("[]");var requests=new AtomicInteger();
        var host=HttpServer.create(new InetSocketAddress("127.0.0.1",17580),0);
        host.createContext("/sgv.json",exchange->{
            try{
                if(!"GET".equals(exchange.getRequestMethod())||!"count=288".equals(exchange.getRequestURI().getQuery())){
                    exchange.sendResponseHeaders(400,-1);return;
                }
                requests.incrementAndGet();
                var data=reply.get().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200,data.length);exchange.getResponseBody().write(data);
            }finally{exchange.close();}
        });
        host.start();
        try{
            check(read(null).state()==HistoryState.NEEDS_ANCHOR&&requests.get()==0,"No anchor: no connection");
            check(read(new HistoryAnchor(ANCHOR.minusSeconds(100),NOW.minusSeconds(61),new BigDecimal("142.5"))).state()
                    ==HistoryState.NEEDS_ANCHOR&&requests.get()==0,"Expired anchor: no connection");
            check(read(GOOD).state()==HistoryState.EMPTY&&requests.get()==1,"Old history route");
            var a=row(ANCHOR,142,"Flat"); var h=row(ANCHOR.minusSeconds(60),124,"Flat"); var lowMarker=row(ANCHOR.minusSeconds(121),27,"Flat");
            reply.set(json(h,h,a,lowMarker));
            var result=read(GOOD);
            check(result.state()==HistoryState.MATCHED_UNVERIFIED&&result.readings().size()==1&&!result.historyProven(),
                  "One row after removing duplicate, anchor and sentinel");
            check(result.readings().get(0).quality()==CgmIntake.Quality.UNVERIFIED_SOURCE
                  &&result.readings().get(0).normalizedMmolL()==null&&IN.snapshot("synthetic-review").isEmpty(),
                  "No trust upgrade, conversion or persistence");
            reply.set(json(a,h,row(ANCHOR.minusSeconds(60),125,"Flat")));
            result=read(GOOD);
            check(result.state()==HistoryState.CONFLICT&&result.readings().isEmpty(),"All-or-nothing conflict");
            reply.set(json(h));check(read(GOOD).state()==HistoryState.ANCHOR_MISMATCH,"Anchor missing");
            reply.set(json(h,row(ANCHOR,143,"Flat")));check(read(GOOD).state()==HistoryState.ANCHOR_MISMATCH,"Anchor differs");
            reply.set(json(a,row(NOW.plusSeconds(1),123,"Flat")));check(read(GOOD).state()==HistoryState.INVALID,"Future row");
            reply.set(json(withWireFields(a,"sgv","2026-01-01T14:59:40.000+0300"),
                           withWireFields(h,"sgv","2026-01-01T06:58:40.000-0500")));
            result=read(GOOD);
            check(result.state()==HistoryState.MATCHED_UNVERIFIED && result.readings().size()==1
                    && result.readings().get(0).raw().measured().equals(ANCHOR.minusSeconds(60)),
                    "Publisher timestamps with opposite zone offsets retain exact measurement time");
            for (String bad : new String[]{
                withWireFields(h,"sgv","2026-01-01T14:58:41.000+0300"),
                withWireFields(h,"sgv","not-a-timestamp"),
                withWireFields(h,"mbg","2026-01-01T14:58:40.000+0300")
            }) {
                reply.set(json(a,h,bad));result=read(GOOD);
                check(result.state()==HistoryState.INVALID && result.readings().isEmpty(),
                      "Reject conflicting wire time, malformed time, or wrong record type without returning partial rows");
            }
            System.out.println("PASS V2 count=288 history review "+checks+"/"+checks+": anchor, replay, conflict; no trust or writes");
        }finally{host.stop(0);}
    }
}
