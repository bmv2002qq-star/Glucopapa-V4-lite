package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Same-signer, separately installed test instrumentation; no classes bundled in CORE. */
public final class FixtureMealPicker extends Instrumentation {
    private boolean returnJournal,revokeJournal,appendJournal,checkCapabilityState,pairRehearsal,checkOldSession;
    private String oldSession,oldPid;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        String mode=args==null?"":args.getString("fixture","");
        checkCapabilityState="GP4CAPBASELINE".equals(mode);
        pairRehearsal="GP4CAPPAIR".equals(mode);
        checkOldSession="GP4CAPOLD".equals(mode);
        if(checkOldSession){oldSession=args.getString("old_session");oldPid=args.getString("old_pid");}
        returnJournal="GP4JOURNALRETURN".equals(mode);
        revokeJournal="GP4JOURNALREVOKE".equals(mode);
        appendJournal="GP4JOURNALAPPEND".equals(mode);
        if (!checkOldSession && !pairRehearsal && !checkCapabilityState && !returnJournal && !revokeJournal && !appendJournal && !"GP4MEALPICKER".equals(mode)) {
            finish(Activity.RESULT_CANCELED, new Bundle());
            return;
        }
        start();
    }

    private void phase(String step){
        var update=new Bundle();update.putString("rehearsal",step);sendStatus(0,update);
    }

    private void rehearsePair(android.content.Context core){
        try(var ipc=core.getContentResolver().acquireUnstableContentProviderClient(
                android.net.Uri.parse("content://org.glukopapa.v4.lite.core.attempts"))){
            if(ipc==null)throw new IllegalStateException("TEST provider not found");
            var began=ipc.call("pair.begin.v2",null,new Bundle());
            String token=began==null?null:began.getString("session");
            if(token==null||!token.matches("[a-f0-9]{32}"))throw new IllegalStateException("No local rehearsal");
            phase("TOKEN:"+token);
            phase("PID:"+android.os.Process.myPid());
            var query=new Bundle();query.putString("session",token);
            String previous="";
            long limit=android.os.SystemClock.elapsedRealtime()+88_000;
            while(android.os.SystemClock.elapsedRealtime()<limit){
                var state=ipc.call("pair.status.v2",null,query);
                if(state==null)throw new IllegalStateException("No local rehearsal state");
                var code=state.getString("code","");
                String step=code.equals("WAITING")?code+"_"+state.getInt("peers",-1):code;
                if(!step.equals(previous)){phase(step);previous=step;}
                if("INVALID_SESSION".equals(step)){
                    phase("INVALID_PID:"+android.os.Process.myPid());
                    var result=new Bundle();result.putString("capability_pair","PASS");
                    finish(Activity.RESULT_OK,result);return;
                }
                if(!java.util.Set.of("WAITING_0","WAITING_1","READY_DRY_RUN").contains(step))throw new IllegalStateException("Unexpected rehearsal state: "+step);
                android.os.SystemClock.sleep(100);
            }
            throw new IllegalStateException("Rehearsal did not observe disposable replacement");
        }catch(android.os.RemoteException stopped){throw new IllegalStateException("TEST provider died",stopped);}
    }

    private void checkOldPair(android.content.Context core){
        String pid=Integer.toString(android.os.Process.myPid());
        if(oldSession==null||!oldSession.matches("[a-f0-9]{32}")
            ||oldPid==null||!oldPid.matches("[1-9][0-9]*")||pid.equals(oldPid))
            throw new IllegalStateException("Expected cold CORE with valid fixture inputs");
        try(var ipc=core.getContentResolver().acquireUnstableContentProviderClient(
                android.net.Uri.parse("content://org.glukopapa.v4.lite.core.attempts"))){
            if(ipc==null)throw new IllegalStateException("TEST provider not found");
            var query=new Bundle();query.putString("session",oldSession);
            var result=ipc.call("pair.status.v2",null,query);
            if(result==null||!"INVALID_SESSION".equals(result.getString("code")))
                throw new IllegalStateException("Old rehearsal survived process loss");
            var out=new Bundle();out.putString("cold_old_session","PASS");out.putString("cold_core_pid",pid);
            finish(Activity.RESULT_OK,out);
        }catch(android.os.RemoteException stopped){throw new IllegalStateException("Cold provider unavailable",stopped);}
    }

    @Override public void onStart() {
        var core = getTargetContext();
        try {
            if(checkCapabilityState||pairRehearsal||checkOldSession){
                if(Build.VERSION.SDK_INT!=36 || !"ranchu".equals(Build.HARDWARE)
                    || !"org.glukopapa.v4.lite.core".equals(core.getPackageName())
                    || (core.getApplicationInfo().flags&android.content.pm.ApplicationInfo.FLAG_TEST_ONLY)==0)
                    throw new IllegalStateException("Protected emulator baseline only");
                var owner=core.getSharedPreferences("working-owner",0);
                if(!owner.getBoolean("ownerConfigured",false) || owner.getLong("journalGrant",0)!=0 || owner.getLong("mealRecordGrant",0)!=0
                    || owner.getLong("injectionRecordGrant",0)!=0)
                    throw new IllegalStateException("Capability mode cannot grant access");
                var path=core.getDatabasePath(CoreFactLedger.DB);
                if(!path.isFile())throw new IllegalStateException("Expected seeded empty TEST profile");
                try(var db=android.database.sqlite.SQLiteDatabase.openDatabase(path.getPath(),null,
                        android.database.sqlite.SQLiteDatabase.OPEN_READONLY);
                    var rows=db.rawQuery("SELECT COUNT(*) FROM core_fact",null);
                    var profile=db.rawQuery("SELECT profile_id,epoch,revision FROM core_profile",null)){
                    if(db.getVersion()!=2||!rows.moveToFirst()||rows.getLong(0)!=0
                        || !profile.moveToFirst()||!"local-owner".equals(profile.getString(0))
                        || profile.getLong(1)!=0||profile.getLong(2)!=0||profile.moveToNext())
                        throw new IllegalStateException("Expected one unchanged fresh V2 TEST profile and no facts");
                }
                if(pairRehearsal){rehearsePair(core);return;}
                if(checkOldSession){checkOldPair(core);return;}
                var result=new Bundle();result.putString("capability_state","PASS");
                finish(Activity.RESULT_OK,result);return;
            }
            if (Build.VERSION.SDK_INT != 36 || !"ranchu".equals(Build.HARDWARE)
                || !"org.glukopapa.v4.lite.core".equals(core.getPackageName())
                || core.getSharedPreferences("functional-ledger-v2", 0).getInt("freshProfileVersion", 0) != 2
                || !core.getSharedPreferences("working-owner", 0).getBoolean("ownerConfigured", false))
                throw new IllegalStateException();
            try (var ledger = new CoreFactLedger(core)) {
                var head = ledger.head("local-owner");
                if(revokeJournal){
                    if(head==null || head.epoch()!=0 || head.revision()!=2)
                        throw new IllegalStateException("Expected only the disposable seeded journal");
                    var fixtureOwner=new WorkingOwnerState(core);
                    if(!fixtureOwner.enabled() || !fixtureOwner.toggle() || fixtureOwner.enabled())
                        throw new IllegalStateException("Expected disposable journal grant revocation");
                    var output=new Bundle();output.putString("journal_revoked","true");
                    finish(Activity.RESULT_OK,output);return;
                }
                if(appendJournal){
                    if(head==null || head.epoch()!=0 || head.revision()!=36)
                        throw new IllegalStateException("Expected the disposable multi-page seed");
                    var writer=new ConfirmedFactWriter(ledger);
                    var owner=new ConfirmedFactWriter.VerifiedScope("local-owner",0,ConfirmedFactWriter.Role.M02);
                    var now=Instant.now();
                    var added=writer.confirmMeal(owner,"fixture-journal-next-row",now.minusSeconds(1),now,meal("FixtureJournalReturn37"));
                    if(added.revision()!=37)throw new IllegalStateException("Expected one new row");
                    var output=new Bundle();output.putString("return_rows","37");
                    finish(Activity.RESULT_OK,output);return;
                }
                if (head == null || head.epoch() != 0 || head.revision() != 0)
                    throw new IllegalStateException();
                var writer = new ConfirmedFactWriter(ledger);
                var owner = new ConfirmedFactWriter.VerifiedScope("local-owner", 0, ConfirmedFactWriter.Role.M02);
                var now = Instant.now();
                if(returnJournal){
                    long revision=0;
                    for(int i=1;i<=36;i++){
                        var result=writer.confirmMeal(owner,"fixture-journal-return-"+i,now.minusSeconds(600-i),now,
                            meal("FixtureJournalReturn"+i));
                        if(result.revision()!=++revision)throw new IllegalStateException("Fixture journal rows");
                    }
                    var output=new Bundle();output.putString("return_rows","36");
                    finish(Activity.RESULT_OK,output);return;
                }
                var old = writer.confirmMeal(owner, "fixture-picker-older", now.minusSeconds(120), now,
                    meal("FixtureOlderMeal"));
                var recent = writer.confirmMeal(owner, "fixture-picker-newer", now.minusSeconds(30), now,
                    meal("FixtureNewerMeal"));
                if (old.revision() != 1 || recent.revision() != 2 || old.factId().equals(recent.factId()))
                    throw new IllegalStateException();
                var result = new Bundle();
                result.putString("older_id", old.factId());
                finish(Activity.RESULT_OK, result);
            }
        } catch (RuntimeException unavailable) {
            var result=new Bundle();
            if(pairRehearsal||checkOldSession){
                result.putString("rehearsal_error",unavailable.getClass().getSimpleName());
                var frames=unavailable.getStackTrace();
                if(frames.length>0){
                    var frame=frames[0];
                    result.putString("rehearsal_frame",frame.getClassName()+"#"+frame.getMethodName()+":"+frame.getLineNumber());
                }
                result.putString("rehearsal_pid",Integer.toString(android.os.Process.myPid()));
            }
            finish(Activity.RESULT_CANCELED,result);
        }
    }

    private static FactCodec.Meal meal(String name) {
        var unknown = new FactCodec.Nutrients(null, null, null, null);
        return new FactCodec.Meal(List.of(new FactCodec.MealLine("r", name, "fixture", "v1",
            FactCodec.Unit.G, BigDecimal.ONE, unknown)), null);
    }
}
