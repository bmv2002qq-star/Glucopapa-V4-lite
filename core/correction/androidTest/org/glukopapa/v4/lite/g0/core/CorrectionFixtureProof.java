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
    static String run(Context c,String mode){
        if("seed".equals(mode)){
            c.deleteDatabase(TypedFixtureStore.DB);
            try(var store=new TypedFixtureStore(c)){
                var svc=new FactService(store);
                var old=(FactService.Committed)svc.submit(TypedFixtureProof.caller(Module.M02,P),TypedFixtureProof.meal(P));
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
                return done.receipt().operationDigest();
            }finally{c.deleteDatabase(TypedFixtureStore.DB);}
        }
        throw new IllegalArgumentException("Mode");
    }
}
