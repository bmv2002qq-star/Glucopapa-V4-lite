package org.glukopapa.v4.lite.working;

import java.math.BigDecimal;
import org.glukopapa.v4.lite.plate.ManualCatalog;
import org.glukopapa.v4.lite.plate.PortionLedger;

public final class CatalogPortionTest {
    private static void check(boolean yes) { if(!yes) throw new AssertionError("Bad portion mapping"); }
    public static void main(String[] args) {
        var catalog=new ManualCatalog("p");
        var first=catalog.create("stable",new ManualCatalog.ManualEntry("Food","Label",PortionLedger.Unit.G,"12,5","0","",""));
        var line=CatalogPortion.meal(first,new BigDecimal("40"),1).items().get(0);
        check(line.nutrients().carbsG().compareTo(new BigDecimal("5"))==0);
        check(line.nutrients().proteinG().signum()==0);
        check(line.nutrients().fatG()==null && line.nutrients().kcal()==null);
        check(line.productId().equals("Food") && line.source().equals("USER_CATALOG:stable:Label") && line.version().equals("manual-v1"));
        try { CatalogPortion.meal(first,BigDecimal.ONE,2);throw new AssertionError("Mismatched unit"); }
        catch(IllegalArgumentException expected) {}
        var newer=catalog.edit("stable",1,new ManualCatalog.ManualEntry("Food","Second label",PortionLedger.Unit.G,"20","0","",""));
        check(CatalogPortion.meal(newer,new BigDecimal("40"),1).items().get(0).nutrients().carbsG().compareTo(new BigDecimal("8"))==0);
        check(CatalogPortion.meal(first,new BigDecimal("40"),1).items().get(0).equals(line));
        check(line.portion().equals(new BigDecimal("40")));
        System.out.println("PASS 8/8 catalog portion, stable source revision, no substituted values");
    }
}
