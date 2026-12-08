package org.glukopapa.v4.lite.working;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Exercises the exact predicate used both before preview and by the V2 writer's transaction claim. */
public final class MixedMealCorrectionProbe {
    private static final FactCodec.Nutrients UNKNOWN=new FactCodec.Nutrients(null,null,null,null);
    private static final FactCodec.Nutrients LABEL=new FactCodec.Nutrients(new BigDecimal("5"),BigDecimal.ZERO,null,new BigDecimal("20"));
    private static final String SOURCE="USER_CATALOG:fixture-id:fixture-label";
    private static int checks;
    private static FactCodec.MealLine line(String id,String name,String source,String version,
            FactCodec.Unit unit,String amount,FactCodec.Nutrients n) {
        return new FactCodec.MealLine(id,name,source,version,unit,new BigDecimal(amount),n);
    }
    private static FactCodec.Meal meal(FactCodec.MealLine... lines) {return new FactCodec.Meal(List.of(lines),null);}
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);checks++;}

    public static void main(String[] args) {
        var g=FactCodec.Unit.G;
        var ml=FactCodec.Unit.ML;
        var catalog=line("a","Catalog",SOURCE,"manual-v1",ml,"40",LABEL);
        var manual=line("b","Manual","manual","v1",g,"37",UNKNOWN);
        var adjusted=line("b","Manual","manual","v1",g,"49",UNKNOWN);
        var second=line("c","Neighbour","manual","v1",g,"20",UNKNOWN);
        var revisedSecond=line("c","Neighbour","manual","v1",g,"21",UNKNOWN);
        var mixed=meal(catalog,manual);
        check(WorkingCorrectionPreview.editableManualMeal(mixed),"mixed meal eligibility");
        check(WorkingCorrectionPreview.editableManualRow(manual) && !WorkingCorrectionPreview.editableManualRow(catalog),
            "only a manual unknown row is selectable for modification");
        check(WorkingCorrectionPreview.amountOnly(mixed,meal(adjusted,catalog)),"one selected manual quantity, sorted canonical rows");
        check(WorkingCorrectionPreview.amountOnly(meal(manual),meal(adjusted)),"existing all-manual scope preserved");
        check(WorkingCorrectionPreview.amountOnly(meal(manual,second),meal(adjusted,second)),"unchanged manual neighbor");
        check(!WorkingCorrectionPreview.amountOnly(mixed,meal(catalog,manual)),"reject no change");
        check(!WorkingCorrectionPreview.amountOnly(meal(catalog,manual,second),meal(catalog,adjusted,revisedSecond)),"reject two quantity changes");

        for(var change:List.of(
            line("a","Catalog",SOURCE,"manual-v1",ml,"41",LABEL),
            line("alternate","Catalog",SOURCE,"manual-v1",ml,"40",LABEL),
            line("a","Other",SOURCE,"manual-v1",ml,"40",LABEL),
            line("a","Catalog","USER_CATALOG:another-id:fixture-label","manual-v1",ml,"40",LABEL),
            line("a","Catalog","external","manual-v1",ml,"40",LABEL),
            line("a","Catalog",SOURCE,"manual-v2",ml,"40",LABEL),
            line("a","Catalog",SOURCE,"manual-v1",g,"40",LABEL),
            line("a","Catalog",SOURCE,"manual-v1",ml,"40",UNKNOWN)))
            check(!WorkingCorrectionPreview.amountOnly(mixed,meal(change,adjusted)),"frozen catalog mutation: "+change);

        for(var change:List.of(
            line("b","Other manual","manual","v1",g,"49",UNKNOWN),
            line("b","Manual","manual","v2",g,"49",UNKNOWN),
            line("b","Manual","different","v1",g,"49",UNKNOWN),
            line("b","Manual","manual","v1",ml,"49",UNKNOWN),
            line("b","Manual","manual","v1",g,"49",LABEL)))
            check(!WorkingCorrectionPreview.amountOnly(mixed,meal(catalog,change)),"manual non-quantity mutation: "+change);

        check(!WorkingCorrectionPreview.editableManualMeal(meal(catalog)),"pure catalog remains read-only");
        var frozenNeighbour=line("z","Other","USER_CATALOG:other-id:other-label","manual-v2",g,"50",LABEL);
        var multi=meal(manual,catalog,frozenNeighbour);
        check(WorkingCorrectionPreview.editableManualMeal(multi),"several frozen catalog rows and manual row are eligible");
        check(WorkingCorrectionPreview.amountOnly(multi,meal(frozenNeighbour,adjusted,catalog)),"both catalog rows stay frozen during the one manual amendment");
        check(!WorkingCorrectionPreview.editableManualMeal(meal(catalog,frozenNeighbour)),"no manual row remains read-only");
        for(var change:List.of(
            line("z","Other",frozenNeighbour.source(),"manual-v2",g,"51",LABEL),
            line("y","Other",frozenNeighbour.source(),"manual-v2",g,"50",LABEL),
            line("z","Changed",frozenNeighbour.source(),"manual-v2",g,"50",LABEL),
            line("z","Other","USER_CATALOG:another-id:other-label","manual-v2",g,"50",LABEL),
            line("z","Other",frozenNeighbour.source(),"manual-v3",g,"50",LABEL),
            line("z","Other",frozenNeighbour.source(),"manual-v2",ml,"50",LABEL),
            line("z","Other",frozenNeighbour.source(),"manual-v2",g,"50",UNKNOWN)))
            check(!WorkingCorrectionPreview.amountOnly(multi,meal(catalog,adjusted,change)),"second frozen catalog mutation: "+change);
        check(!WorkingCorrectionPreview.amountOnly(multi,meal(catalog,adjusted)),"cannot remove second catalog row");
        check(!WorkingCorrectionPreview.editableManualMeal(meal(manual,catalog,line("z","Other","USER_CATALOG:","manual-v2",g,"50",LABEL))),"empty catalog source suffix remains invalid");
        check(!WorkingCorrectionPreview.editableManualMeal(new FactCodec.Meal(List.of(catalog,manual),"plan")),"no plan");
        check(!WorkingCorrectionPreview.amountOnly(mixed,meal(adjusted)),"never remove the catalog portion");
        check(!WorkingCorrectionPreview.amountOnly(mixed,meal(catalog,adjusted,second)),"never add a portion");
        var tooMany=new ArrayList<>(List.of(catalog,manual));
        for(int i=0;i<7;i++)tooMany.add(line("row-"+i,"Manual "+i,"manual","v1",g,"1",UNKNOWN));
        check(!WorkingCorrectionPreview.editableManualMeal(new FactCodec.Meal(tooMany,null)),"max eight rows");
        System.out.println("PASS mixed manual correction predicate: "+checks+" focused checks");
    }
}
