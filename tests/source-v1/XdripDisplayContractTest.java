import java.math.BigDecimal;
import java.time.*;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.source.XdripDisplayContract;
import org.glukopapa.v4.lite.source.XdripDisplayContract.*;
public final class XdripDisplayContractTest{
    static int count;
    static final String A="a".repeat(64),B="b".repeat(64),PKG=XdripDisplayContract.DEFAULT_PACKAGE,AUTH=XdripDisplayContract.AUTHORITY;
    static final Pin PIN=new Pin(PKG,AUTH,A,1,"fixture-release");
    static final Observed OK=new Observed(PKG,AUTH,A,1,"fixture-release",1000,true,true,true);
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static final CgmIntake INTAKE=new CgmIntake(Duration.ZERO);
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);count++;}
    static void reject(Runnable r){try{r.run();}catch(SecurityException|IllegalArgumentException e){count++;return;}throw new AssertionError("Expected rejection");}
    public static void main(String[]args){
        check(XdripDisplayContract.match(PIN,OK).matched(),"identity match");
        for(Observed o:new Observed[]{null,new Observed(PKG,AUTH,B,1,"fixture-release",1000,true,true,true),
            new Observed(PKG,AUTH,A,1,"other-release",1000,true,true,true),
            new Observed(PKG,AUTH,A,1,null,1000,true,true,true),
            new Observed(PKG,AUTH,A,2,"fixture-release",1000,true,true,true),new Observed("other",AUTH,A,1,"fixture-release",1000,true,true,true),
            new Observed(PKG,"other",A,1,"fixture-release",1000,true,true,true),new Observed(PKG,AUTH,A,1,"fixture-release",1000,false,true,true),
            new Observed(PKG,AUTH,A,1,"fixture-release",1000,true,false,true),new Observed(PKG,AUTH,A,1,"fixture-release",1000,true,true,false),
            new Observed(PKG,AUTH,A,1,"fixture-release",-1,true,true,true)})
            check(!XdripDisplayContract.match(PIN,o).matched(),"identity refusal");
        check(!XdripDisplayContract.match(null,OK).matched(),"no implicit pin");
        reject(()->new Pin(PKG,AUTH,"bad",1,"fixture-release"));
        var row=new DisplayRow(T.toEpochMilli(),new BigDecimal("180.125"),"Flat",true,false);
        var obs=XdripDisplayContract.decode("synthetic-p1",PIN,OK,row,T,INTAKE);
        check(obs.reading().raw().unit()==CgmIntake.Unit.MG_DL&&obs.reading().raw().value().equals(row.mgdl()),"raw display retained");
        check(obs.reading().quality()==CgmIntake.Quality.UNVERIFIED_SOURCE&&obs.reading().normalizedMmolL()==null,"identity is not validation");
        check(obs.reading().key().sourceId().equals(XdripDisplayContract.SOURCE)&&!obs.historyProven(),"separate source, no history");
        check(Boolean.TRUE.equals(obs.upstreamStale())&&Boolean.FALSE.equals(obs.upstreamReallyStale()),"upstream status");
        check(obs.reading().raw().eventId().equals("display-"+row.timestampMs()),"timestamp identity");
        reject(()->XdripDisplayContract.decode("synthetic-p1",null,OK,row,T,INTAKE));
        reject(()->XdripDisplayContract.decode("synthetic-p1",PIN,OK,new DisplayRow(0,null,null,null,null),T,INTAKE));
        check(INTAKE.snapshot("synthetic-p1").isEmpty(),"no persistence");
        System.out.println("PASS XdripDisplayContract "+count+"/"+count);
    }
}
