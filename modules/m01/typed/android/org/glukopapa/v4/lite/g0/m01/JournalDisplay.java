package org.glukopapa.v4.lite.g0.m01;
import java.math.BigDecimal;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.glukopapa.v4.lite.journal.JournalReport.*;

final class JournalDisplay {
    record Line(String text,boolean voided){}
    record View(String header,List<Line> rows){}
    private static String value(BigDecimal n){return n==null?"нет данных":n.stripTrailingZeros().toPlainString();}
    private static String total(RecordedTotal t,String unit){
        return value(t.knownSum())+(t.knownSum()==null?"":" "+unit)+"; записей с неизвестным значением: "+t.unknownCount();
    }
    static View render(TypedJournalClient.Snapshot s,ZoneId zone){
        var r=s.report();
        var format=DateTimeFormatter.ofPattern("HH:mm:ss").withZone(zone);
        var rows=new ArrayList<Line>();
        for(var f:r.rows()){
            String label;
            if(f.payload() instanceof Meal m)label="Еда · углеводы: "+value(m.carbsG())+(m.carbsG()==null?"":" г");
            else if(f.payload() instanceof Injection i)label="Запись укола · "+(i.insulinClass()==InsulinClass.RAPID?"короткий":"длительный")+" · "+value(i.recordedUnits())+" ЕД";
            else if(f.payload() instanceof Cgm g)label="CGM · "+(g.displayValue()==null?"нет достоверного значения":value(g.displayValue())+" ммоль/л")+" · "+
                switch(g.freshness()){case FRESH->"свежие";case STALE->"устарели";case UNKNOWN->"давность неизвестна";};
            else throw new IllegalStateException("Unknown fact");
            boolean voided=f.state()==State.VOIDED;
            rows.add(new Line(format.format(f.occurred())+" · "+label+"\n"+(voided?"АННУЛИРОВАНО — не включено в итоги":f.version()>1?"Исправленная запись · версия "+f.version():"Записано"),voided));
        }
        return new View("Испытательный журнал — только синтетические записи\nПолнота реальной истории не подтверждена\nРевизия "+s.revision()+" · Эпоха "+s.epoch()+"\nЗаписанные углеводы: "+total(r.carbsG(),"г")+
            "\nЗаписанный короткий инсулин: "+total(r.rapidUnits(),"ЕД")+"\nЗаписанный длительный инсулин: "+total(r.basalUnits(),"ЕД"),List.copyOf(rows));
    }
}
