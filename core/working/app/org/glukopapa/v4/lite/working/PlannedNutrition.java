package org.glukopapa.v4.lite.working;

import java.util.*;
import org.glukopapa.v4.lite.plate.ManualCatalog;
import org.glukopapa.v4.lite.plate.PortionLedger;

/** Display-only plan composition. No journal writes, food confirmation, or dose calculation. */
final class PlannedNutrition {
    interface ExactVersion { Optional<ManualCatalog.Version> find(String id,long revision); }
    static String read(PrivateMealPlan.Snapshot snapshot,ExactVersion catalog){
        return read(snapshot,catalog,false);
    }
    static String read(PrivateMealPlan.Snapshot snapshot,ExactVersion catalog,boolean showMissingRows){
        var portions=new ArrayList<PortionLedger.Portion>();int ordinal=0,unresolved=0;
        var missing=new StringBuilder();
        for(var row:snapshot.rows()){
            String rowId="plan-"+ordinal++;
            if(row.direct()!=null){unresolved++;if(showMissingRows)detail(missing,ordinal,row.label(),"ручной состав всей порции не учитывается в этой сводке");continue;}
            var ref=row.catalog();
            if(ref==null || ref.archived()){
                unresolved++;
                if(showMissingRows) detail(missing,ordinal,row.label(),ref==null?"без карточки":"архивная ссылка");
                continue;
            }
            try{
                var v=catalog.find(ref.id(),ref.revision()).orElse(null);
                if(v==null || !v.id().equals(ref.id()) || v.revision()!=ref.revision()
                        || !v.displayName().equals(row.label()) || !v.declaredSource().equals(ref.source())
                        || v.product().basis()!=row.unit()){
                    unresolved++;
                    if(showMissingRows) detail(missing,ordinal,row.label(),"точная версия карточки недоступна");
                    continue;
                }
                portions.add(new PortionLedger.Portion(rowId,v.product(),row.unit(),row.quantity()));
            }catch(RuntimeException unavailable){
                unresolved++;
                if(showMissingRows) detail(missing,ordinal,row.label(),"точная версия карточки недоступна");
            }
        }
        var totals=portions.isEmpty()?null:PortionLedger.nutrition(portions);
        return "Состав плана · не запись о съеденном\n"
            +"Строк с найденной версией своей карточки: "+portions.size()+" из "+snapshot.rows().size()+"\n"
            +"Совпадение версии карточки не подтверждает точность её состава.\n"
            +"Углеводы: "+format(totals==null?null:totals.carbsG(),unresolved," г")+"\n"
            +"Белки: "+format(totals==null?null:totals.proteinG(),unresolved," г")+"\n"
            +"Жиры: "+format(totals==null?null:totals.fatG(),unresolved," г")+"\n"
            +"Энергия: "+format(totals==null?null:totals.kcal(),unresolved," ккал")
            +missing;
    }
    private static void detail(StringBuilder out,int number,String label,String reason){
        out.append('\n').append("Строка ").append(number).append(" · ").append(label).append(": ").append(reason);
    }
    private static String format(PortionLedger.Subtotal subtotal,int unresolved,String unit){
        if(unresolved!=0 || subtotal==null || subtotal.unknownCount()!=0 || subtotal.knownSum()==null)
            return "неполные данные";
        return subtotal.knownSum().stripTrailingZeros().toPlainString()+unit;
    }
}
