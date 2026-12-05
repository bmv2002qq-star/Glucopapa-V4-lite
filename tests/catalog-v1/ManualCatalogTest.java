import java.math.BigDecimal;
import org.glukopapa.v4.lite.plate.ManualCatalog;
import org.glukopapa.v4.lite.plate.ManualCatalog.ManualEntry;
import org.glukopapa.v4.lite.plate.PortionLedger.*;
public final class ManualCatalogTest {
    static int count;
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);count++;}
    static void reject(Runnable r){try{r.run();}catch(IllegalArgumentException|IllegalStateException|NullPointerException e){count++;return;}throw new AssertionError("Unexpected acceptance");}
    static ManualEntry entry(String name,Unit unit,String carbs){return new ManualEntry(name,"synthetic-label",unit,carbs,"","0",null);}
    public static void main(String[] args){
        var c=new ManualCatalog("synthetic-p1");
        var first=c.create("synthetic-product",entry("synthetic-food",Unit.G,"1,25"));
        check(first.product().per100().carbsG().equals(new BigDecimal("1.25")),"comma decimal");
        check(first.product().per100().proteinG()==null&&first.product().per100().fatG().signum()==0,"null vs zero");
        check(first.product().source().equals("USER_ENTERED:synthetic-label")&&first.product().version().equals("manual-v1"),"provenance");
        reject(()->c.create("synthetic-product",entry("duplicate",Unit.G,"1")));
        var second=c.edit("synthetic-product",1,entry("synthetic-updated",Unit.ML,"2.50"));
        check(second.revision()==2&&second.product().basis()==Unit.ML,"new version");
        check(c.exact("synthetic-product",1).orElseThrow().equals(first),"old version preserved");
        check(c.visible("synthetic-product").orElseThrow().equals(second),"visible current");
        reject(()->c.edit("synthetic-product",1,entry("stale",Unit.G,"1")));
        reject(()->new Portion("r",second.product(),Unit.G,BigDecimal.ONE));
        c.hide("synthetic-product",2);
        check(c.visible("synthetic-product").isEmpty()&&c.visibleList().isEmpty(),"hidden");
        check(c.exact("synthetic-product",2).orElseThrow().equals(second),"history retained");
        reject(()->c.edit("synthetic-product",2,entry("hidden",Unit.G,"1")));
        reject(()->c.show("synthetic-product",1));
        c.show("synthetic-product",2);
        check(c.visible("synthetic-product").orElseThrow().equals(second),"restored visibility");
        check(new ManualCatalog("synthetic-p2").exact("synthetic-product",1).isEmpty(),"profile isolation");
        reject(()->new ManualEntry("synthetic","",Unit.G,"1",null,null,null));
        for(String bad:new String[]{"-1","1e3","1,2.3","1 000","1.0000001","1000001","NaN","+1"}){
            reject(()->ManualCatalog.parseNutrient(bad));
        }
        check(ManualCatalog.parseNutrient(" ")==null,"unknown blank");
        check(ManualCatalog.parseNutrient("0").signum()==0,"known zero");
        check(c.visibleList().size()==1,"no extra rows");
        System.out.println("PASS ManualCatalog "+count+"/"+count);
    }
}
