import java.math.BigDecimal;
import java.time.*;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.source.*;
import org.glukopapa.v4.lite.source.XdripDisplayContract.*;
public final class ProviderReadGateTest {
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static final String PKG=XdripDisplayContract.DEFAULT_PACKAGE,AUTH=XdripDisplayContract.AUTHORITY,SHA="a".repeat(64);
    static final Pin PIN=new Pin(PKG,AUTH,SHA,1,"fixture-release");
    static final Observed OK=new Observed(PKG,AUTH,SHA,1,"fixture-release",1000,true,true,true);
    static final Observed CHANGED=new Observed(PKG,AUTH,SHA,2,"fixture-release",1000,true,true,true);
    static final DisplayRow ROW=new DisplayRow(T.toEpochMilli(),new BigDecimal("180"),"Flat",false,false);
    static final CgmIntake INTAKE=new CgmIntake(Duration.ZERO);
    static int count;
    static class Fake implements ProviderReadGate.Port {
        Observed before=OK,after=OK;DisplayRow row=ROW;int observations,reads;
        public Observed observe(){return observations++==0?before:after;}
        public DisplayRow readDisplay(){reads++;return row;}
    }
    static Observation read(Fake f,Pin pin){return ProviderReadGate.read("synthetic-p1",pin,f,T,INTAKE);}
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);count++;}
    static void reject(Runnable r,Class<? extends RuntimeException> type){
        try{r.run();}catch(RuntimeException e){if(type.isInstance(e)){count++;return;}throw e;}
        throw new AssertionError("Expected rejection");
    }
    public static void main(String[]args){
        Fake f=new Fake();var o=read(f,PIN);
        check(f.observations==2&&f.reads==1,"observe-read-observe");
        check(o.identity().matched()&&!o.historyProven()&&o.reading().normalizedMmolL()==null,"no trust promotion");
        Fake noPin=new Fake();reject(()->read(noPin,null),SecurityException.class);
        check(noPin.reads==0&&noPin.observations==0,"no pin no query");
        Fake wrong=new Fake();wrong.before=CHANGED;reject(()->read(wrong,PIN),SecurityException.class);
        check(wrong.reads==0,"wrong identity no query");
        Fake changed=new Fake();changed.after=CHANGED;reject(()->read(changed,PIN),SecurityException.class);
        Fake releaseBefore=new Fake();
        releaseBefore.before=new Observed(PKG,AUTH,SHA,1,"other-release",1000,true,true,true);
        reject(()->read(releaseBefore,PIN),SecurityException.class);
        check(releaseBefore.reads==0,"release name mismatch blocks query");
        Fake releaseAfter=new Fake();
        releaseAfter.after=releaseBefore.before;
        reject(()->read(releaseAfter,PIN),SecurityException.class);
        check(releaseAfter.reads==1,"changed release discarded after query");
        Fake uid=new Fake();uid.after=new Observed(PKG,AUTH,SHA,1,"fixture-release",1001,true,true,true);reject(()->read(uid,PIN),SecurityException.class);
        Fake gone=new Fake();gone.after=null;reject(()->read(gone,PIN),SecurityException.class);
        Fake absent=new Fake();absent.row=null;reject(()->read(absent,PIN),IllegalStateException.class);
        Fake invalid=new Fake();invalid.row=new DisplayRow(0,null,null,null,null);reject(()->read(invalid,PIN),IllegalArgumentException.class);
        check(INTAKE.snapshot("synthetic-p1").isEmpty(),"no persistence");
        System.out.println("PASS ProviderReadGate "+count+"/"+count);
    }
}
