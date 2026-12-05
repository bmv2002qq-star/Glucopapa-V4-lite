package org.glukopapa.v4.lite.g0.core;
import android.database.sqlite.SQLiteDatabase;
import java.time.Instant;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.correction.CorrectionCodec;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.wire.FactWire;

/** Audit preserved original receipt identities on a private candidate, including inactive epochs. */
final class RestoreReceiptAudit {
    private static void check(boolean ok,String message){if(!ok)throw new IllegalStateException(message);}
    private static long count(SQLiteDatabase db,String sql){
        try(var c=db.rawQuery(sql,null)){check(c.moveToFirst(),"Audit count");return c.getLong(0);}
    }
    private static boolean profile(String p){return "synthetic-p1".equals(p)||"synthetic-p2".equals(p);}
    private static boolean fixture(String s){return s!=null&&s.matches("synthetic-[A-Za-z0-9_-]{1,100}");}
    static void verify(SQLiteDatabase db,long revision,long epoch){
        var state=TypedFixtureStore.state(db);
        check(state[0]==revision&&state[1]==epoch,"Audit stamp");
        String union="SELECT revision,epoch,profile FROM fact UNION ALL SELECT revision,epoch,profile FROM cgm_reading UNION ALL SELECT revision,epoch,profile FROM correction_history UNION ALL SELECT revision,epoch,profile FROM settings_history";
        try(var c=db.rawQuery("SELECT revision,epoch,profile FROM ("+union+") ORDER BY revision LIMIT 10001",null)){
            long last=0;int rows=0;
            while(c.moveToNext()){
                long rev=c.getLong(0),origin=c.getLong(1);
                check(++rows<=10000&&rev>last&&rev<=revision&&origin>=0&&origin<=epoch&&profile(c.getString(2)),"Global history stamp");
                last=rev;
            }
        }
        long facts=count(db,"SELECT count(*) FROM fact"),receipts=count(db,"SELECT count(*) FROM receipt");
        check(facts==receipts&&facts<=500,"Create receipt cardinality");
        long seen=0;
        try(var c=db.rawQuery("SELECT r.profile,r.owner,r.epoch,r.request_id,r.digest,r.fact_id,r.revision,f.kind,f.occurred,f.confirmed,f.version FROM receipt r JOIN fact f ON r.profile=f.profile AND r.fact_id=f.id AND r.owner=f.owner AND r.epoch=f.epoch AND r.revision=f.revision",null)){
            while(c.moveToNext()){
                seen++;String p=c.getString(0),owner=c.getString(1),id=c.getString(5);
                var kind=FactIntent.Kind.valueOf(c.getString(7));
                check(profile(p)&&fixture(id)&&fixture(c.getString(3))&&c.getLong(10)==1,"Create identity");
                var key=new FactIntent.Key(p,owner,c.getString(3),c.getLong(2));
                Instant occurred=Instant.parse(c.getString(8)),confirmed=Instant.parse(c.getString(9));
                check(!confirmed.isBefore(occurred),"Create chronology");
                String draft;
                if(kind==FactIntent.Kind.MEAL){
                    check(owner.equals("M02"),"Meal owner");
                    var meal=UnifiedFixture.meal(db,p,id);
                    for(var item:meal.items())check(fixture(item.rowId())&&fixture(item.productId())&&fixture(item.source())&&fixture(item.version()),"Meal origin");
                    draft=FactCodec.mealDigest(meal,occurred);
                }else{
                    check(owner.equals("M03"),"Injection owner");
                    var injection=UnifiedFixture.injection(db,p,id);
                    check(fixture(injection.medicationId()),"Medication origin");
                    draft=FactCodec.injectionDigest(injection,occurred);
                }
                check(FactCodec.confirmedDigest(key,kind,draft,occurred,confirmed).equals(c.getString(4)),"Create receipt digest");
            }
        }
        check(seen==receipts&&count(db,"SELECT count(*) FROM (SELECT profile,fact_id FROM receipt GROUP BY profile,fact_id HAVING count(*)<>1)")==0,"Create receipt coverage");
        long history=count(db,"SELECT count(*) FROM correction_history"),corrections=count(db,"SELECT count(*) FROM correction_receipt");
        check(history==corrections&&history<=1000,"Correction receipt cardinality");seen=0;
        try(var c=db.rawQuery("SELECT r.profile,r.actor,r.epoch,r.request_id,r.fact_id,r.previous_version,r.version,r.revision,r.owner,r.kind,r.state,r.digest,h.occurred,h.confirmed,h.payload FROM correction_receipt r JOIN correction_history h ON r.profile=h.profile AND r.fact_id=h.id AND r.version=h.version AND r.revision=h.revision AND r.epoch=h.epoch AND r.owner=h.owner AND r.kind=h.kind AND r.state=h.state",null)){
            while(c.moveToNext()){
                seen++;String p=c.getString(0),id=c.getString(4);
                var key=new Key(p,Actor.valueOf(c.getString(1)),c.getString(3),c.getLong(2));
                var owner=Actor.valueOf(c.getString(8));var kind=FactIntent.Kind.valueOf(c.getString(9));var stateValue=State.valueOf(c.getString(10));
                check(profile(p)&&fixture(id)&&fixture(key.requestId())&&c.getLong(6)==c.getLong(5)+1,"Correction identity");
                Instant occurred=Instant.parse(c.getString(12)),confirmed=Instant.parse(c.getString(13));
                var decoded=FactWire.decodeRequest(c.getBlob(14));
                check(decoded instanceof FactWire.Submit,"History packet");
                var packet=(FactWire.Submit)decoded;
                check(packet.profile().equals(p)&&packet.epoch()==key.epoch()&&packet.requestId().equals("synthetic-history")&&packet.occurred().equals(occurred)&&!packet.confirmed().isAfter(confirmed),"History packet identity");
                Replacement replacement=null;
                if(stateValue==State.CONFIRMED){
                    check(packet.confirmed().equals(confirmed),"Replacement chronology");
                    if(packet.payload() instanceof FactWire.MealData m)replacement=new Meal(m.meal());
                    else if(packet.payload() instanceof FactWire.InjectionData i)replacement=new Injection(i.injection());
                    else throw new IllegalStateException("Replacement kind");
                }
                var req=new Request(key,id,owner,kind,c.getLong(5),stateValue,confirmed,stateValue==State.CONFIRMED?occurred:null,replacement);
                check(CorrectionCodec.digest(req).equals(c.getString(11)),"Correction receipt digest");
            }
        }
        check(seen==corrections&&count(db,"SELECT count(*) FROM (SELECT profile,fact_id,version FROM correction_receipt GROUP BY profile,fact_id,version HAVING count(*)<>1)")==0,"Correction receipt coverage");
    }
}
