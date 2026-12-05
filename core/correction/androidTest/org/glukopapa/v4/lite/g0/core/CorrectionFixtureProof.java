package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import java.time.Instant;
import org.glukopapa.v4.lite.contract.FactIntent.Kind;
import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.core.FactService.Lookup;
import org.glukopapa.v4.lite.correction.CorrectionCodec.*;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;
import org.glukopapa.v4.lite.g0.core.CorrectionFixtureStore.*;

/** Staged proof; use only after schema activation and reciprocal collision enforcement. */
final class CorrectionFixtureProof{
    static final String P=TypedFixtureProof.P;
    static final Instant T=TypedFixtureProof.T,C=T.plusSeconds(60);
    static final Key K=new Key(P,Actor.M01,"synthetic-correction",0);
    static void check(boolean b,String s){if(!b)throw new IllegalStateException(s);}
    static Request voidMeal(String id){return new Request(K,id,Actor.M02,Kind.MEAL,1,State.VOIDED,C,null,null);}
    static void replacementAndNamespace(Context c){
        c.deleteDatabase(TypedFixtureStore.DB);
        try(var store=new TypedFixtureStore(c)){
            var svc=new FactService(store);
            var caller=TypedFixtureProof.caller(Module.M02,P);
            var original=(FactService.Committed)svc.submit(caller,TypedFixtureProof.meal(P));
            var F=original.receipt().factId();
            var lines=java.util.List.of(
                new org.glukopapa.v4.lite.contract.FactCodec.MealLine("synthetic-a","synthetic-product","synthetic-source","synthetic-v1",
                    org.glukopapa.v4.lite.contract.FactCodec.Unit.G,TypedFixtureProof.n("1"),
                    new org.glukopapa.v4.lite.contract.FactCodec.Nutrients(TypedFixtureProof.n("0.12"),null,null,null)),
                new org.glukopapa.v4.lite.contract.FactCodec.MealLine("synthetic-b","synthetic-product","synthetic-source","synthetic-v1",
                    org.glukopapa.v4.lite.contract.FactCodec.Unit.G,TypedFixtureProof.n("1"),
                    new org.glukopapa.v4.lite.contract.FactCodec.Nutrients(TypedFixtureProof.n("0.88"),null,null,null)));
            var replacement=new org.glukopapa.v4.lite.contract.FactCodec.Meal(lines,null);
            var key=new Key(P,Actor.M02,"synthetic-replace",0);
            var request=new Request(key,F,Actor.M02,Kind.MEAL,1,State.CONFIRMED,C,T,new Meal(replacement));
            var corrections=new CorrectionFixtureStore(store);
            var done=(CorrectionFixtureStore.Committed)corrections.correct(Actor.M02,P,request,Fault.NONE);
            var row=corrections.current(P,0).facts().get(0);
            check(row.version()==2&&row.revision()==2&&row.state()==State.CONFIRMED,"Replacement projection");
            check(((Meal)row.payload()).payload().totals().carbsG().compareTo(java.math.BigDecimal.ONE)==0,"Numeric canonical total");
            var collided=new FactService.Submit("synthetic-replace",P,0,T,T,TypedFixtureProof.meal(P).payload());
            TypedFixtureProof.err(svc.submit(caller,collided),FactService.Code.CONFLICT);
            check(TypedFixtureStore.state(store.getReadableDatabase())[0]==2,"Collision leaves revision");
            check(corrections.correct(Actor.M02,P,request,Fault.NONE).equals(done),"Replacement replay");
            var linked=(FactService.Committed)svc.submit(TypedFixtureProof.caller(Module.M03,P),TypedFixtureProof.injection(P,F));
            check(linked.revision()==3,"Corrected confirmed meal link");
            var voidKey=new Key(P,Actor.M01,"synthetic-void-second",0);
            var voidRequest=new Request(voidKey,F,Actor.M02,Kind.MEAL,2,State.VOIDED,C.plusSeconds(1),null,null);
            check(corrections.correct(Actor.M01,P,voidRequest,Fault.NONE) instanceof CorrectionFixtureStore.Committed,"Void replacement");
            var rows=corrections.current(P,0).facts();
            check(rows.size()==2&&rows.get(1).id().equals(F)&&rows.get(1).version()==3&&rows.get(1).state()==State.VOIDED,"Latest version and retained historical link");
        }finally{c.deleteDatabase(TypedFixtureStore.DB);}
    }
    static String run(Context c,String mode){
        if("seed".equals(mode)){
            replacementAndNamespace(c);
            c.deleteDatabase(TypedFixtureStore.DB);
            try(var store=new TypedFixtureStore(c)){
                var svc=new FactService(store);
                var old=(FactService.Committed)svc.submit(TypedFixtureProof.caller(Module.M02,P),TypedFixtureProof.meal(P));
                // Reconstruct the exact v2 synthetic schema, preserving the existing fact and receipt.
                var db=store.getWritableDatabase();UnifiedFixtureProof.removeCorrectionSchema(db);db.setVersion(2);
            }
            try(var store=new TypedFixtureStore(c)){
                var svc=new FactService(store);
                check(store.getWritableDatabase().getVersion()==5,"v2 to v5 migration");
                var old=(FactService.Committed)svc.lookup(TypedFixtureProof.caller(Module.M02,P),new Lookup("synthetic-meal",P,0));
                check(old.receipt().version()==1&&old.revision()==1,"Migration original receipt");
                var req=voidMeal(old.receipt().factId());
                var corrections=new CorrectionFixtureStore(store);
                for(Fault fault:new Fault[]{Fault.AFTER_HISTORY,Fault.AFTER_RECEIPT}){
                    try{corrections.correct(Actor.M01,P,req,fault);throw new AssertionError("Missing fault");}
                    catch(IllegalStateException expected){check(expected.getMessage().startsWith("Injected correction"),"Wrong fault");}
                    check(TypedFixtureStore.state(store.getReadableDatabase())[0]==1,"Rollback revision");
                    check(corrections.lookup(Actor.M01,P,K).equals(new Failure(CorrectionFixtureStore.Code.NOT_AVAILABLE)),"Rollback receipt");
                }
                var done=(CorrectionFixtureStore.Committed)corrections.correct(Actor.M01,P,req,Fault.NONE);
                check(done.receipt().version()==2&&done.receipt().revision()==2,"Version");
                check(corrections.correct(Actor.M01,P,req,Fault.NONE).equals(done),"Replay");
                check(corrections.correct(Actor.M03,P,req,Fault.NONE).equals(new Failure(CorrectionFixtureStore.Code.DENIED)),"Wrong actor");
                check(svc.lookup(TypedFixtureProof.caller(Module.M02,P),new Lookup("synthetic-meal",P,0)).equals(old),"Original receipt");
                var current=corrections.current(P,0);
                check(current.revision()==2&&current.facts().size()==1&&current.facts().get(0).state()==State.VOIDED&&current.facts().get(0).version()==2,"Current void projection");
                var rejected=svc.submit(TypedFixtureProof.caller(Module.M03,P),TypedFixtureProof.injection(P,old.receipt().factId()));
                TypedFixtureProof.err(rejected,FactService.Code.INVALID_INPUT);
                var conflictKey=new Key(P,Actor.M02,"synthetic-meal",0);
                var conflictReq=new Request(conflictKey,old.receipt().factId(),Actor.M02,Kind.MEAL,2,State.VOIDED,C,null,null);
                check(corrections.correct(Actor.M02,P,conflictReq,Fault.NONE).equals(new Failure(CorrectionFixtureStore.Code.CONFLICT)),"Create namespace conflict");
                return done.receipt().operationDigest();
            }
        }
        if("verify".equals(mode)){
            try(var store=new TypedFixtureStore(c)){
                var corrections=new CorrectionFixtureStore(store);var svc=new FactService(store);
                var original=(FactService.Committed)svc.lookup(TypedFixtureProof.caller(Module.M02,P),new Lookup("synthetic-meal",P,0));
                var done=(CorrectionFixtureStore.Committed)corrections.lookup(Actor.M01,P,K);
                check(corrections.correct(Actor.M01,P,voidMeal(original.receipt().factId()),Fault.NONE).equals(done),"Durable replay");
                check(original.receipt().version()==1&&done.receipt().version()==2,"Original immutable");
                check(TypedFixtureStore.state(store.getReadableDatabase())[0]==2,"No duplicates");
                check(corrections.current(P,0).facts().get(0).state()==State.VOIDED,"Durable current projection");
                return done.receipt().operationDigest();
            }finally{c.deleteDatabase(TypedFixtureStore.DB);}
        }
        throw new IllegalArgumentException("Mode");
    }
}
