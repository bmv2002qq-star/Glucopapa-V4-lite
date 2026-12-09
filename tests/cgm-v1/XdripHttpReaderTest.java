import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.concurrent.atomic.AtomicReference;
import org.glukopapa.v4.lite.cgm.*;
public final class XdripHttpReaderTest{
    static int count;
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static final CgmIntake INTAKE=new CgmIntake(Duration.ZERO);
    static final String ROW="{\"type\":\"sgv\",\"_id\":\"synthetic-event\",\"date\":"+T.toEpochMilli()+",\"sgv\":180.125,\"units_hint\":\"mmol\"}";
    record Reply(int status,byte[] body){}
    static Reply reply(int status,String body){return new Reply(status,body.getBytes(StandardCharsets.UTF_8));}
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);count++;}
    static Clock twoReads(Instant begin,Instant end){
        return new Clock(){
            private int index;
            @Override public ZoneId getZone(){return ZoneOffset.UTC;}
            @Override public Clock withZone(ZoneId zone){throw new UnsupportedOperationException();}
            @Override public Instant instant(){
                return switch(index++){case 0 -> begin;case 1 -> end;
                    default -> throw new AssertionError("Unexpected test clock read");};
            }
        };
    }
    static String at(Instant stamp){return "["+ROW.replace("180.125","180").replace(Long.toString(T.toEpochMilli()),Long.toString(stamp.toEpochMilli()))+"]";}
    /** Shape from official xDrip 99484ef; all field values below are made up. */
    static void publisherShape(AtomicReference<Reply> response)throws Exception{
        var measured=T.minusMillis(3_211);
        var fmt=java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSZ",java.util.Locale.US);
        for(var zone:java.util.List.of(ZoneOffset.ofHours(3),ZoneOffset.ofHoursMinutes(-3,-30))){
            var stamp=fmt.withZone(zone).format(measured);
            var wire=("""
                [{"_id":"invented-fixture","device":"Mock","dateString":"%s","sysTime":"%s",
                  "date":%d,"sgv":144,"delta":-0.500,"direction":"Flat","noise":1,
                  "filtered":143000,"unfiltered":144000,"rssi":100,"type":"sgv","units_hint":"mmol"}]
                """).formatted(stamp,stamp,measured.toEpochMilli());
            response.set(reply(200,wire));
            var batch=XdripHttpReader.readLatestV2("synthetic-p1",Clock.fixed(T,ZoneOffset.UTC),INTAKE);
            check(!batch.historyProven()&&batch.readings().size()==1,"publisher live response is only a display point");
            var row=batch.readings().get(0);
            check(row.raw().measured().equals(measured)&&row.raw().value().intValueExact()==144
                &&row.raw().unit()==CgmIntake.Unit.MG_DL,"publisher offsets and display-unit hint do not change wire measurement");
            check(row.quality()==CgmIntake.Quality.UNVERIFIED_SOURCE&&row.normalizedMmolL()==null
                &&INTAKE.snapshot("synthetic-p1").isEmpty(),"publisher-shaped HTTP remains unverified and unsaved");
        }
        System.out.println("PASS official xDrip 99484ef wire shape at positive and negative offsets, display hint is not wire unit");
    }
    static void receiptTimes(AtomicReference<Reply> reply)throws Exception{
        Instant sample=T.plusMillis(800),received=T.plusMillis(1200);
        reply.set(reply(200,at(sample)));
        var b=XdripHttpReader.readLatestV2("synthetic-p1",twoReads(T,received),INTAKE);
        check(b.readings().size()==1&&b.readings().get(0).quality()==CgmIntake.Quality.UNVERIFIED_SOURCE
            &&b.readings().get(0).received().equals(received),"sample arriving during GET can be shown as unverified");
        reply.set(reply(200,at(received.plusMillis(1))));
        var future=XdripHttpReader.readLatestV2("synthetic-p1",twoReads(T,received),INTAKE);
        check(future.readings().size()==1&&future.readings().get(0).quality()==CgmIntake.Quality.INVALID,
            "measurement later than receipt remains invalid");
        reply.set(reply(200,"[]"));
        try{
            XdripHttpReader.readLatestV2("synthetic-p1",twoReads(T,T.minusMillis(1)),INTAKE);
            throw new AssertionError("clock rollback accepted");
        }catch(IOException expected){count++;}
        System.out.println("PASS live xDrip receipt time: in-flight point, future point and backwards clock");
    }
    static void reject(AtomicReference<Reply> r,Reply v)throws Exception{
        r.set(v);try{XdripHttpReader.read("synthetic-p1",1,T,INTAKE);}catch(IOException e){count++;return;}
        throw new AssertionError("Invalid response accepted");
    }
    public static void main(String[] args)throws Exception{
        var response=new AtomicReference<>(reply(200,"["+ROW+"]"));
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",17580),0);
        server.createContext("/sgv.json",e->{
            try{
                if(!"GET".equals(e.getRequestMethod())||!"count=1".equals(e.getRequestURI().getQuery())){e.sendResponseHeaders(400,-1);return;}
                Reply r=response.get();if(r.status()==302)e.getResponseHeaders().add("Location","http://127.0.0.1:17580/sgv.json");
                e.getResponseHeaders().add("Content-Type","application/json");
                e.sendResponseHeaders(r.status(),r.body().length);
                e.getResponseBody().write(r.body());
            }finally{e.close();}
        });
        server.start();
        try{
            var b=XdripHttpReader.read("synthetic-p1",1,T,INTAKE);
            check(b.readings().size()==1&&!b.historyProven(),"local HTTP batch");
            var x=b.readings().get(0);
            check(x.raw().value().toPlainString().equals("180.125")&&x.raw().unit()==CgmIntake.Unit.MG_DL,"exact wire decimal");
            check(x.quality()==CgmIntake.Quality.UNVERIFIED_SOURCE&&x.normalizedMmolL()==null,"no trust escalation");
            check(INTAKE.snapshot("synthetic-p1").isEmpty(),"no automatic persistence");
            reject(response,reply(302,"[]"));reject(response,reply(500,"[]"));
            reject(response,reply(200,"["+ROW+","+ROW+"]"));
            reject(response,reply(200,"["+ROW+"] junk"));
            reject(response,reply(200,"["+ROW.replace("\"sgv\":180.125","\"sgv\":180,\"sgv\":181")+"]"));
            reject(response,reply(200,"["+ROW.replace("180.125","01")+"]"));
            reject(response,reply(200,"["+ROW.replace("180.125","1e1000000")+"]"));
            reject(response,reply(200,"["+ROW.replace("synthetic-event","\\uD800")+"]"));
            reject(response,new Reply(200,new byte[]{(byte)0xff}));
            reject(response,reply(200," ".repeat(XdripHttpReader.MAX_BYTES+1)));
            response.set(reply(200,"[]"));
            check(XdripHttpReader.read("synthetic-p1",1,T,INTAKE).readings().isEmpty(),"empty response");
            publisherShape(response);
            receiptTimes(response);
            System.out.println("PASS XdripHttpReader "+count+"/"+count);
        }finally{server.stop(0);}
    }
}
