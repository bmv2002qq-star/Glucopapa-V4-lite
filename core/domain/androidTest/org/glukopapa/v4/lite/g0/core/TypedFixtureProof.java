package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import android.database.Cursor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.wire.FactWire;
import org.glukopapa.v4.lite.core.FactService.*;
import org.glukopapa.v4.lite.security.AccessPolicy.*;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;

final class TypedFixtureProof {
    static final String SHA="a".repeat(64),P="synthetic-p1";
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static BigDecimal n(String s){return new BigDecimal(s);}
    static Caller caller(Module m,String profile){
        return new Caller(new Identity(1000,"org.synthetic",SHA,Domain.TEST),
            new Registry(m,"org.synthetic",SHA,Domain.TEST,1,1,true,profile,EnumSet.allOf(Port.class)));
    }
    static Submit meal(String profile){
        var m=new FactCodec.Meal(List.of(new FactCodec.MealLine("synthetic-row","synthetic-product","synthetic-source","synthetic-v1",
            FactCodec.Unit.G,n("1.00"),new FactCodec.Nutrients(n("0.123456789"),null,n("0"),null))),null);
        return new Submit("synthetic-meal",profile,0,T,T,new MealInput(m,m.totals()));
    }
    static Submit injection(String profile,String link){
        return new Submit("synthetic-injection",profile,0,T,T,new InjectionInput(
            new FactCodec.Injection("synthetic-med",FactCodec.InsulinClass.RAPID,n("1"),link)));
    }
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static void err(Response r,Code c){check(r instanceof FactService.Error e&&e.outcome()==c,"Expected "+c+" got "+r);}
    static long count(TypedFixtureStore s,String table){
        try(Cursor c=s.getReadableDatabase().rawQuery("SELECT count(*) FROM "+table,null)){c.moveToFirst();return c.getLong(0);}
    }
    static Response exchange(TypedFixtureTransport transport,Caller caller,FactWire.Request request){
        FactWire.Response response=FactWire.decodeResponse(transport.exchange(caller,FactWire.encodeRequest(request)));
        if(response instanceof FactWire.Committed c)return new Committed(c.receipt(),c.revision());
        if(response instanceof FactWire.Error e)return new FactService.Error(Code.valueOf(e.code().name()));
        throw new IllegalStateException("Unknown wire response");
    }
    static Response wireSubmit(TypedFixtureTransport transport,Caller caller,Submit req){
        FactWire.Payload p;
        if(req.payload() instanceof MealInput m)p=new FactWire.MealData(m.meal(),m.declaredTotals());
        else if(req.payload() instanceof InjectionInput i)p=new FactWire.InjectionData(i.injection());
        else throw new IllegalStateException("Unknown payload");
        return exchange(transport,caller,new FactWire.Submit(req.requestId(),req.profile(),req.epoch(),req.occurred(),req.confirmed(),p));
    }
    static Response wireLookup(TypedFixtureTransport transport,Caller caller,Lookup req){
        return exchange(transport,caller,new FactWire.Lookup(req.requestId(),req.profile(),req.epoch()));
    }
    static String run(Context context,String mode){
        var a=caller(Module.M02,P);var b=caller(Module.M03,P);
        if("seed".equals(mode)){
            context.deleteDatabase(TypedFixtureStore.DB);
            for(var fault:List.of(TypedFixtureStore.Fault.AFTER_FACT,TypedFixtureStore.Fault.AFTER_RECEIPT)){
                try(var store=new TypedFixtureStore(context,fault)){
                    err(new FactService(store).submit(a,meal(P)),Code.UNKNOWN_OUTCOME);
                    check(count(store,"fact")==0&&count(store,"meal_line")==0&&count(store,"receipt")==0,"rollback");
                }
            }
            try(var store=new TypedFixtureStore(context)){
                var svc=new FactService(store);
                var transport=new TypedFixtureTransport(svc);
                check(FactWire.decodeResponse(transport.exchange(a,new byte[]{0})).equals(new FactWire.Error(FactWire.Code.INVALID_INPUT)),"malformed wire");
                check(count(store,"fact")==0,"malformed packet must not write");
                err(wireSubmit(transport,b,meal(P)),Code.DENIED);
                check(count(store,"receipt")==0,"wrong actor must not write");
                var m=(Committed)wireSubmit(transport,a,meal(P));
                check(m.revision()==1&&svc.submit(a,meal(P)).equals(m),"idempotence");
                var conflict=new Submit("synthetic-meal",P,0,T,T.plusNanos(1),meal(P).payload());
                err(svc.submit(a,conflict),Code.CONFLICT);
                err(svc.lookup(b,new Lookup("synthetic-meal",P,0)),Code.NOT_AVAILABLE);
                err(svc.submit(caller(Module.M03,"synthetic-p2"),injection("synthetic-p2",m.receipt().factId())),Code.INVALID_INPUT);
                var i=(Committed)wireSubmit(transport,b,injection(P,m.receipt().factId()));
                check(i.revision()==2&&count(store,"fact")==2&&count(store,"receipt")==2,"linked fact");
                try(Cursor c=store.getReadableDatabase().rawQuery("SELECT carbs,protein,fat FROM meal_line",null)){
                    check(c.moveToFirst()&&"0.123456789".equals(c.getString(0))&&c.isNull(1)&&"0".equals(c.getString(2)),"decimal/null fidelity");
                }
                return m.receipt().digest()+":"+i.receipt().digest();
            }
        }
        if("verify".equals(mode)){
            try(var store=new TypedFixtureStore(context)){
                var svc=new FactService(store);
                var transport=new TypedFixtureTransport(svc);
                var m=(Committed)wireLookup(transport,a,new Lookup("synthetic-meal",P,0));
                var i=(Committed)wireLookup(transport,b,new Lookup("synthetic-injection",P,0));
                check(svc.submit(a,meal(P)).equals(m)&&svc.submit(b,injection(P,m.receipt().factId())).equals(i),"durable receipts");
                check(count(store,"fact")==2&&count(store,"receipt")==2&&count(store,"meal_line")==1,"no duplicate");
                store.getWritableDatabase().execSQL("UPDATE state SET epoch=1");
                err(svc.lookup(a,new Lookup("synthetic-meal",P,0)),Code.UNKNOWN_OUTCOME);
                err(svc.submit(a,meal(P)),Code.UNKNOWN_OUTCOME);
                return m.receipt().digest()+":"+i.receipt().digest();
            }finally{context.deleteDatabase(TypedFixtureStore.DB);}
        }
        throw new IllegalArgumentException("Bad proof mode");
    }
}
