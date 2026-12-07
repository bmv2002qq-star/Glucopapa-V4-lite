package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

public final class NativeRestoreLossInstrument extends Instrumentation {
    private static final String PROFILE="qa-receipt-loss";
    private static final String OP="932798ce-3ed5-4ad1-b908-28d48de28ffa";
    private static final String WRONG="16a97ed2-b613-4c08-bf28-5e50268f9435";
    private String phase;
    @Override public void onCreate(Bundle args){super.onCreate(args);phase=args==null?"":args.getString("phase","");start();}
    private static void check(boolean ok,String step){if(!ok)throw new AssertionError(step);}
    private static void countReceipt(CoreFactLedger ledger){
        try(var c=ledger.getReadableDatabase().rawQuery("SELECT count(*) FROM qa_restore_receipt",null)){
            check(c.moveToFirst() && c.getLong(0)==1,"Exactly one operation stored");
        }
    }
    @Override public void onStart(){
        var c=getTargetContext();var out=new Bundle();
        if(!"org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName())
            || !"ranchu".equals(Build.HARDWARE) || Build.VERSION.SDK_INT!=36){
            finish(Activity.RESULT_CANCELED,out);return;
        }
        char[] phrase="QA fixture only for native process loss".toCharArray();
        var witness=c.getFilesDir().toPath().resolve("qa-native-witness");
        byte[] selected=null,original=null,again=null;
        try(var ledger=new CoreFactLedger(c)) {
            if("apply-loss".equals(phase)){
                check(ledger.head(PROFILE)==null && !Files.exists(witness),"Clean QA package");
                ledger.initializeProfile(PROFILE);
                var db=ledger.getWritableDatabase();
                var canonical=QaLedgerBackup.schema(db);
                var time=Instant.parse("2026-01-04T12:00:00Z");
                var line=new FactCodec.MealLine("item","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                    new FactCodec.Nutrients(null,null,null,null));
                var meal=new FactCodec.Meal(List.of(line),null);
                var writer=new ConfirmedFactWriter(ledger);
                var m=new ConfirmedFactWriter.VerifiedScope(PROFILE,0,ConfirmedFactWriter.Role.M02);
                var first=writer.confirmMeal(m,"first-fixture",time,time,meal);
                var shot=writer.confirmInjection(new ConfirmedFactWriter.VerifiedScope(PROFILE,0,ConfirmedFactWriter.Role.M03),
                    "second-fixture",time,time,new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,first.factId()));
                selected=new WorkingLedgerBackup(c,ledger).create(PROFILE,phrase);
                var third=writer.confirmMeal(m,"third-fixture",time,time,meal);
                var json=new org.json.JSONArray();
                json.put(android.os.Process.myPid()).put(first.factId()).put(shot.factId()).put(third.factId());
                json.put(first.digest()).put(shot.digest()).put(third.digest()).put(new org.json.JSONArray(canonical));
                try(var stream=new java.io.FileOutputStream(witness.toFile())){
                    stream.write(json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    stream.getFD().sync();
                }
                db.execSQL(QaLedgerBackup.DDL);
                var restore=new QaLedgerRestore(c,ledger,canonical);
                try(var review=restore.prepare(selected,PROFILE,phrase,OP)){
                    restore.confirm(review,phrase,true);
                }
                throw new AssertionError("No result can return in loss phase");
            } else if("reconcile".equals(phase)){
                android.util.Log.i("V4NativeReceipt","RECONCILE_BEGIN");
                var json=new org.json.JSONArray(new String(Files.readAllBytes(witness), java.nio.charset.StandardCharsets.UTF_8));
                check(json.getInt(0)!=android.os.Process.myPid(),"Must reconcile in a different process");
                var items=json.getJSONArray(7);
                var canonical=new ArrayList<String>();
                for(int i=0;i<items.length();i++)canonical.add(items.getString(i));
                var head=new CoreFactLedger.Head(1,2);
                check(head.equals(ledger.head(PROFILE)),"Restored native journal head");
                countReceipt(ledger);
                android.util.Log.i("V4NativeReceipt","RECONCILE_HEAD_PRESENT");
                var restore=new QaLedgerRestore(c,ledger,canonical);
                var backup=new QaLedgerBackup(c,ledger,canonical);
                original=restore.receiptOriginal(PROFILE,OP,phrase);
                try(var old=backup.material(original,PROFILE,phrase)){
                    check(old.preview().epoch()==0 && old.preview().revision()==3 && old.facts().size()==3,"Prior snapshot");
                    for(int i=0;i<3;i++)check(old.facts().get(i).id().equals(json.getString(i+1))
                        && old.facts().get(i).digest().equals(json.getString(i+4)),"Exact prior facts");
                    check(old.facts().get(1).linked().equals(old.facts().get(0).id()),"Prior link");
                }
                try(var restored=backup.material(backup.create(PROFILE,phrase),PROFILE,phrase)){
                    check(restored.preview().epoch()==1 && restored.facts().size()==2,"Projected current snapshot");
                    for(int i=0;i<2;i++)check(restored.facts().get(i).id().equals(json.getString(i+1))
                        && restored.facts().get(i).digest().equals(json.getString(i+4)),"Exact restored facts");
                    check(restored.facts().get(1).linked().equals(restored.facts().get(0).id()),"Restored link");
                }
                again=restore.receiptOriginal(PROFILE,OP,phrase);
                check(Arrays.equals(original,again),"Replay returns the same protected file");
                try{
                    restore.receiptOriginal(PROFILE,WRONG,phrase);
                    throw new AssertionError("Wrong operation unexpectedly matched");
                }catch(IOException e){check("No committed restore receipt".equals(e.getMessage()),"Wrong operation refusal");}
                check(head.equals(ledger.head(PROFILE)),"Reconciliation never changed journal");
                countReceipt(ledger);
                out.putString("detail","New process found exact committed operation, old and restored facts match, repeated lookup was read-only, wrong operation rejected");
                out.putString("result","PASS");
            } else throw new IllegalArgumentException("Unknown QA phase");
        } catch(Exception|AssertionError|LinkageError e) {
            out.putString("phase",phase+": "+e.getClass().getSimpleName()+": "+e.getMessage());
        } finally {
            Arrays.fill(phrase,'\u0000');
            if(selected!=null)Arrays.fill(selected,(byte)0);
            if(original!=null)Arrays.fill(original,(byte)0);
            if(again!=null)Arrays.fill(again,(byte)0);
        }
        finish(out.containsKey("result")?Activity.RESULT_OK:Activity.RESULT_CANCELED,out);
    }
}
