package org.glukopapa.v4.lite.working;

import java.math.BigDecimal;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.plate.ManualCatalog.Version;
import org.glukopapa.v4.lite.plate.PortionLedger;

/** Only rescales user-declared label quantities to the entered portion; never computes treatment. */
final class CatalogPortion {
    private CatalogPortion() {}
    static FactCodec.Meal meal(Version selected,BigDecimal quantity,int picked) {
        if(selected==null || picked<1 || picked>2) throw new IllegalArgumentException("Missing catalog portion");
        var unit=picked==1?PortionLedger.Unit.G:PortionLedger.Unit.ML;
        var portion=new PortionLedger.Portion("catalog-row",selected.product(),unit,quantity);
        var line=PortionLedger.nutrition(List.of(portion)).lines().get(0);
        String from="USER_CATALOG:"+selected.id()+":"+selected.declaredSource();
        var typed=new FactCodec.MealLine(line.rowId(),selected.displayName(),from,line.productVersion(),
            FactCodec.Unit.valueOf(unit.name()),line.quantity(),
            new FactCodec.Nutrients(line.carbsG(),line.proteinG(),line.fatG(),line.kcal()));
        return new FactCodec.Meal(List.of(typed),null);
    }
}
