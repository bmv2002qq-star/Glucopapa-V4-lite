package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import android.database.Cursor;

final class TypedIpcAdmin {
    static String run(Context c,String mode){
        var prefs=c.getSharedPreferences(TypedFixtureProvider.PREFS,0);
        synchronized(RegistryState.class){
            switch(mode){
                case "seed":
                    RegistryState.setEnabled(c,RegistryState.enabled(c));
                    if(!prefs.edit().clear().commit())throw new IllegalStateException("Gate reset");
                    c.deleteDatabase(TypedFixtureStore.DB);
                    try(var store=new TypedFixtureStore(c)){store.getWritableDatabase();}
                    if(!prefs.edit().putBoolean("M01",true).putBoolean("M02",true).putBoolean("M03",true).commit())throw new IllegalStateException("Gate init");
                    return "seeded";
                case "disable":
                case "enable":
                    if(!prefs.edit().putBoolean("M02",mode.equals("enable")).commit())throw new IllegalStateException("Gate update");
                    return mode;
                case "seedModelInput":
                    RegistryState.setEnabled(c,RegistryState.enabled(c));
                    if(!prefs.edit().clear().commit())throw new IllegalStateException("Gate reset");
                    c.deleteDatabase(TypedFixtureStore.DB);
                    try(var store=new TypedFixtureStore(c)){
                        var svc=new org.glukopapa.v4.lite.core.FactService(store);
                        var meal=(org.glukopapa.v4.lite.core.FactService.Committed)svc.submit(TypedFixtureProof.caller(org.glukopapa.v4.lite.security.AccessPolicy.Module.M02,"synthetic-p1"),TypedFixtureProof.meal("synthetic-p1"));
                        svc.submit(TypedFixtureProof.caller(org.glukopapa.v4.lite.security.AccessPolicy.Module.M03,"synthetic-p1"),TypedFixtureProof.injection("synthetic-p1",meal.receipt().factId()));
                        var t=TypedFixtureProof.T;
                        new SettingsFixtureStore(store).commit("synthetic-p1",0,0,new SettingsFixtureStore.Values("UTC",null,null,null),t,t,SettingsFixtureStore.Fault.NONE);
                        if(TypedFixtureStore.state(store.getReadableDatabase())[0]!=3)throw new IllegalStateException("Model fixture seed");
                    }
                    return "model fixture seeded";
                case "seedChangeScope":
                    // Called after the normal empty seed. Interleave other-profile and settings revisions.
                    try(var store=new TypedFixtureStore(c)){
                        var svc=new org.glukopapa.v4.lite.core.FactService(store);
                        var actor=org.glukopapa.v4.lite.security.AccessPolicy.Module.M02;
                        for(String p:java.util.List.of("synthetic-p1","synthetic-p2")){
                            if(!(svc.submit(TypedFixtureProof.caller(actor,p),TypedFixtureProof.meal(p)) instanceof org.glukopapa.v4.lite.core.FactService.Committed))
                                throw new IllegalStateException("Change scope meal");
                        }
                        var t=TypedFixtureProof.T;
                        for(String p:java.util.List.of("synthetic-p1","synthetic-p2")){
                            if(new SettingsFixtureStore(store).commit(p,0,0,new SettingsFixtureStore.Values("UTC",null,null,null),t,t,SettingsFixtureStore.Fault.NONE).status()!=SettingsFixtureStore.Status.COMMITTED)
                                throw new IllegalStateException("Change scope settings");
                        }
                        var source=new org.glukopapa.v4.lite.cgm.CgmIntake.Source("synthetic-p1","synthetic-scope",true);
                        var raw=new org.glukopapa.v4.lite.cgm.CgmIntake.Raw("synthetic-scope-event",null,org.glukopapa.v4.lite.cgm.CgmIntake.Unit.MMOL_L,t,null);
                        new UnifiedFixture(store).append(source,0,java.util.List.of(raw),t,false);
                        if(TypedFixtureStore.state(store.getReadableDatabase())[0]!=5)throw new IllegalStateException("Change scope revision");
                    }
                    return "scoped change events at revisions 1 and 5";
                case "restoreChangeScope":
                    try(var store=new TypedFixtureStore(c)){
                        var backup=new FixtureBackup(c);var saved=backup.create(store);
                        try{
                            if(!FixtureRestore.restore(store,backup,saved,5,0,FixtureRestore.Fault.NONE).equals(new FixtureRestore.Stamp(6,1)))
                                throw new IllegalStateException("Change scope restore stamp");
                        }finally{backup.cleanup();}
                    }catch(java.io.IOException e){throw new IllegalStateException(e);}
                    return "change scope restored";
                case "restoreRecordingEmpty":
                    try(var store=new TypedFixtureStore(c)){
                        var backup=new FixtureBackup(c);var saved=backup.create(store);
                        try{
                            if(!FixtureRestore.restore(store,backup,saved,0,0,FixtureRestore.Fault.NONE).equals(new FixtureRestore.Stamp(1,1)))throw new IllegalStateException("Recording restore stamp");
                        }finally{backup.cleanup();}
                    }catch(java.io.IOException e){throw new IllegalStateException(e);}
                    return "empty recording fixture restored";
                case "verifyRecordingEpoch":
                    try(var store=new TypedFixtureStore(c)){
                        var snapshot=new CorrectionFixtureStore(store).current("synthetic-p1",1);
                        if(snapshot.revision()!=3||snapshot.facts().size()!=2||TypedFixtureProof.count(store,"receipt")!=2)throw new IllegalStateException("Restored recording counts");
                        var meal=snapshot.facts().stream().filter(f->f.kind()==org.glukopapa.v4.lite.contract.FactIntent.Kind.MEAL).findFirst().orElseThrow();
                        var injection=snapshot.facts().stream().filter(f->f.kind()==org.glukopapa.v4.lite.contract.FactIntent.Kind.INJECTION).findFirst().orElseThrow();
                        if(!((org.glukopapa.v4.lite.correction.CorrectionCodec.Injection)injection.payload()).payload().mealFactId().equals(meal.id()))throw new IllegalStateException("Restored link");
                    }
                    return "two current-generation records; old drafts denied; linked";
                case "restoreModelInput":
                    try(var store=new TypedFixtureStore(c)){
                        var backup=new FixtureBackup(c);var saved=backup.create(store);
                        try{
                            var restored=FixtureRestore.restore(store,backup,saved,3,0,FixtureRestore.Fault.NONE);
                            if(!restored.equals(new FixtureRestore.Stamp(4,1)))throw new IllegalStateException("Model restore stamp");
                        }finally{backup.cleanup();}
                    }catch(java.io.IOException e){throw new IllegalStateException(e);}
                    return "model fixture restored";
                case "enableModelRows":
                    if(!prefs.edit().putBoolean(ModelInputProvider.ROWS_GATE,true).commit())
                        throw new IllegalStateException("Fixture rows gate");
                    return mode;
                case "enableModelInput":
                case "disableModelInput":
                    if(!prefs.edit().putBoolean("M04_INPUT",mode.equals("enableModelInput")).putBoolean("M05_INPUT",mode.equals("enableModelInput")).commit())throw new IllegalStateException("Model input gate");
                    return mode;
                case "seedChart":
                    RegistryState.setEnabled(c,RegistryState.enabled(c));
                    c.deleteDatabase(TypedFixtureStore.DB);
                    try(var store=new TypedFixtureStore(c)){
                        var u=new UnifiedFixture(store);
                        var t=java.time.Instant.parse("2026-01-01T00:00:00Z");
                        var a=new org.glukopapa.v4.lite.cgm.CgmIntake.Source("synthetic-p1","synthetic-a",true);
                        var b=new org.glukopapa.v4.lite.cgm.CgmIntake.Source("synthetic-p1","synthetic-b",false);
                        var unit=org.glukopapa.v4.lite.cgm.CgmIntake.Unit.MMOL_L;
                        var rows=java.util.List.of(
                            new org.glukopapa.v4.lite.cgm.CgmIntake.Raw("synthetic-chart-1",new java.math.BigDecimal("6"),unit,t,null),
                            new org.glukopapa.v4.lite.cgm.CgmIntake.Raw("synthetic-chart-2",new java.math.BigDecimal("7"),unit,t.plusSeconds(300),null),
                            new org.glukopapa.v4.lite.cgm.CgmIntake.Raw("synthetic-chart-3",null,unit,t.plusSeconds(600),null),
                            new org.glukopapa.v4.lite.cgm.CgmIntake.Raw("synthetic-chart-4",new java.math.BigDecimal("8"),unit,t.plusSeconds(900),null),
                            new org.glukopapa.v4.lite.cgm.CgmIntake.Raw("synthetic-chart-5",new java.math.BigDecimal("9"),unit,t.plusSeconds(2100),null));
                        u.append(a,0,rows,t.plusSeconds(2100),false);
                        u.append(b,0,java.util.List.of(rows.get(0)),t,false);
                        if(u.snapshot("synthetic-p1",0).revision()!=6)throw new IllegalStateException("Chart seed");
                    }
                    return "chart seeded";
                case "seedCgm":
                    try(var store=new TypedFixtureStore(c)){
                        var u=new UnifiedFixture(store);
                        var t=java.time.Instant.parse("2026-01-01T00:00:00Z");
                        var a=new org.glukopapa.v4.lite.cgm.CgmIntake.Source("synthetic-p1","synthetic-a",true);
                        var b=new org.glukopapa.v4.lite.cgm.CgmIntake.Source("synthetic-p1","synthetic-b",false);
                        var one=new org.glukopapa.v4.lite.cgm.CgmIntake.Raw("synthetic-event",new java.math.BigDecimal("180"),org.glukopapa.v4.lite.cgm.CgmIntake.Unit.MG_DL,t,null);
                        var unknown=new org.glukopapa.v4.lite.cgm.CgmIntake.Raw("synthetic-missing",null,org.glukopapa.v4.lite.cgm.CgmIntake.Unit.MG_DL,t,null);
                        u.append(a,0,java.util.List.of(one,unknown),t,false);
                        u.append(b,0,java.util.List.of(one),t,false);
                        if(u.snapshot("synthetic-p1",0).revision()!=5)throw new IllegalStateException("CGM revision");
                    }
                    return "3 CGM rows";
                case "verify":
                    try(var store=new TypedFixtureStore(c)){
                        var db=store.getReadableDatabase();
                        try(Cursor q=db.rawQuery("SELECT (SELECT count(*) FROM fact),(SELECT count(*) FROM meal_line),(SELECT count(*) FROM injection),(SELECT count(*) FROM receipt),(SELECT revision FROM state)",null)){
                            if(!q.moveToFirst()||q.getInt(0)!=2||q.getInt(1)!=2||q.getInt(2)!=1||q.getInt(3)!=2||q.getInt(4)!=5)
                                throw new IllegalStateException("Unexpected fact counts");
                        }
                        try(Cursor q=db.rawQuery("SELECT count(*) FROM injection i JOIN meal m ON i.profile=m.profile AND i.meal_id=m.id",null)){
                            if(!q.moveToFirst()||q.getInt(0)!=1)throw new IllegalStateException("Missing explicit link");
                        }
                    }
                    return "2 facts; 2 receipts; linked";
                case "correctJournal":
                    try(var store=new TypedFixtureStore(c)){
                        var base=new UnifiedFixture(store).snapshot("synthetic-p1",0);
                        if(base.revision()!=5)throw new IllegalStateException("Unexpected initial revision");
                        var meal=base.facts().stream().filter(f->f.kind().equals("MEAL")).findFirst().orElseThrow();
                        var injection=base.facts().stream().filter(f->f.kind().equals("INJECTION")).findFirst().orElseThrow();
                        var corrections=new CorrectionFixtureStore(store);
                        var t=java.time.Instant.parse("2026-01-01T00:02:00Z");
                        var a=org.glukopapa.v4.lite.correction.CorrectionCodec.Actor.M01;
                        var req=new org.glukopapa.v4.lite.correction.CorrectionCodec.Request(
                            new org.glukopapa.v4.lite.correction.CorrectionCodec.Key("synthetic-p1",a,"synthetic-journal-void",0),
                            meal.id(),org.glukopapa.v4.lite.correction.CorrectionCodec.Actor.M02,org.glukopapa.v4.lite.contract.FactIntent.Kind.MEAL,
                            1,org.glukopapa.v4.lite.correction.CorrectionCodec.State.VOIDED,t,null,null);
                        if(!(corrections.correct(a,"synthetic-p1",req,CorrectionFixtureStore.Fault.NONE) instanceof CorrectionFixtureStore.Committed))
                            throw new IllegalStateException("Journal void failed");
                        var updated=new org.glukopapa.v4.lite.correction.CorrectionCodec.Request(
                            new org.glukopapa.v4.lite.correction.CorrectionCodec.Key("synthetic-p1",a,"synthetic-journal-replace",0),
                            injection.id(),org.glukopapa.v4.lite.correction.CorrectionCodec.Actor.M03,org.glukopapa.v4.lite.contract.FactIntent.Kind.INJECTION,
                            1,org.glukopapa.v4.lite.correction.CorrectionCodec.State.CONFIRMED,t,injection.occurred(),
                            new org.glukopapa.v4.lite.correction.CorrectionCodec.Injection(new org.glukopapa.v4.lite.contract.FactCodec.Injection(
                                injection.injection().medicationId(),injection.injection().insulinClass(),new java.math.BigDecimal("2"),null)));
                        if(!(corrections.correct(a,"synthetic-p1",updated,CorrectionFixtureStore.Fault.NONE) instanceof CorrectionFixtureStore.Committed))
                            throw new IllegalStateException("Journal replacement failed");
                        return "2 corrections; revision 7";
                    }
                case "seedVoidIntent":
                case "seedVoidUi":
                    try(var store=new TypedFixtureStore(c)){
                        var svc=new org.glukopapa.v4.lite.core.FactService(store);
                        var meal=TypedFixtureProof.meal("synthetic-p1");
                        var req=new org.glukopapa.v4.lite.core.FactService.Submit(mode.equals("seedVoidUi")?"synthetic-void-ui-test":"synthetic-void-intent-test","synthetic-p1",0,
                            meal.occurred(),meal.confirmed(),meal.payload());
                        var result=(org.glukopapa.v4.lite.core.FactService.Committed)svc.submit(TypedFixtureProof.caller(org.glukopapa.v4.lite.security.AccessPolicy.Module.M02,"synthetic-p1"),req);
                        if(result.revision()!=(mode.equals("seedVoidUi")?11:9))throw new IllegalStateException("Void intent fixture revision");
                        return result.receipt().factId();
                    }
                case "seedReplacement":
                    try(var store=new TypedFixtureStore(c)){
                        var svc=new org.glukopapa.v4.lite.core.FactService(store);
                        var m=TypedFixtureProof.meal("synthetic-p1");
                        var mr=new org.glukopapa.v4.lite.core.FactService.Submit("synthetic-replacement-meal","synthetic-p1",0,m.occurred(),m.confirmed(),m.payload());
                        var meal=(org.glukopapa.v4.lite.core.FactService.Committed)svc.submit(TypedFixtureProof.caller(org.glukopapa.v4.lite.security.AccessPolicy.Module.M02,"synthetic-p1"),mr);
                        var i=TypedFixtureProof.injection("synthetic-p1",meal.receipt().factId());
                        var ir=new org.glukopapa.v4.lite.core.FactService.Submit("synthetic-replacement-injection","synthetic-p1",0,i.occurred(),i.confirmed(),i.payload());
                        var injection=(org.glukopapa.v4.lite.core.FactService.Committed)svc.submit(TypedFixtureProof.caller(org.glukopapa.v4.lite.security.AccessPolicy.Module.M03,"synthetic-p1"),ir);
                        if(meal.revision()!=13||injection.revision()!=14)throw new IllegalStateException("Replacement seed");
                        return meal.receipt().factId()+":"+injection.receipt().factId();
                    }
                case "enableCorrection":
                    if(!prefs.edit().putBoolean("M01",true).putBoolean(CorrectionFixtureProvider.GATE,true).commit())throw new IllegalStateException("Correction gate");
                    return "correction enabled";
                case "disableCorrection":
                    if(!prefs.edit().putBoolean(CorrectionFixtureProvider.GATE,false).commit())throw new IllegalStateException("Correction gate");
                    return "correction disabled";
                case "disableJournal":
                case "enableJournal":
                    RegistryState.setEnabled(c,RegistryState.enabled(c));
                    if(!prefs.edit().putBoolean("M01",mode.equals("enableJournal")).commit())throw new IllegalStateException("Journal gate");
                    return mode;
                case "cleanup":
                    RegistryState.setEnabled(c,RegistryState.enabled(c));
                    if(!prefs.edit().clear().commit())throw new IllegalStateException("Gate cleanup");
                    c.deleteDatabase(TypedFixtureStore.DB);
                    if(c.getDatabasePath(TypedFixtureStore.DB).exists())throw new IllegalStateException("Fixture remains");
                    return "clean";
                default:throw new IllegalArgumentException("Unknown mode");
            }
        }
    }
}
