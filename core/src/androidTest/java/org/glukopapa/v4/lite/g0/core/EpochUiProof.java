package org.glukopapa.v4.lite.g0.core;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import java.time.*;
import java.util.List;
import java.math.BigDecimal;
import org.glukopapa.v4.lite.cgm.CgmIntake.*;
final class EpochUiProof{
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static String run(Instrumentation i,Context c)throws Exception{
        var backup=new FixtureBackup(c);backup.cleanup();c.deleteDatabase(TypedFixtureStore.DB);
        String p="synthetic-p1";Instant t=TypedFixtureProof.T;
        FixtureBackup.Stamp saved;
        try(var store=new TypedFixtureStore(c)){
            new UnifiedFixture(store).append(new Source(p,"synthetic-a",true),0,List.of(new Raw("synthetic-epoch-cgm",new BigDecimal("180"),Unit.MG_DL,t,null)),t,false);
            new SettingsFixtureStore(store).commit(p,0,0,new SettingsFixtureStore.Values("UTC",null,null,null),t,t,SettingsFixtureStore.Fault.NONE);
            saved=backup.create(store);
        }
        Activity a=i.startActivitySync(new Intent(c,SettingsFixtureActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            SettingsUiProof.await(i,a,"Эпоха 0");
            SettingsUiProof.set(i,a,SettingsUiProof.SENS,"2");
            try(var store=new TypedFixtureStore(c)){
                check(FixtureRestore.restore(store,backup,saved,2,0,FixtureRestore.Fault.NONE).equals(new FixtureRestore.Stamp(3,1)),"Restore generation");
            }
            SettingsUiProof.tap(i,a,"Сохранить тестовые настройки");
            SettingsUiProof.await(i,a,"Состояние недоступно");
            try(var store=new TypedFixtureStore(c)){
                var snap=new SettingsFixtureStore(store).current(p);
                check(snap.epoch()==1&&snap.revision()==3&&snap.effective().values().sensitivityMmolLPerUnit()==null,"Stale UI did not write");
            }
            SettingsUiProof.tap(i,a,"Перечитать настройки");
            SettingsUiProof.await(i,a,"Эпоха 1");
            SettingsUiProof.set(i,a,SettingsUiProof.SENS,"3");
            SettingsUiProof.tap(i,a,"Сохранить тестовые настройки");
            SettingsUiProof.await(i,a,"Сохранено в CORE · Версия 2 · Ревизия 4 · Эпоха 1");
        }finally{i.runOnMainSync(a::finish);i.waitForIdleSync();}
        Activity chart=i.startActivitySync(new Intent(c,CgmDashboardActivity.class)
            .putExtra("day",t.atZone(ZoneId.systemDefault()).toLocalDate().toString()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            CgmDashboardProof.await(i,chart,"Эпоха 1",1,0,1);
            return "restored epoch settings stale write denied explicit reload and new edit; CGM current generation";
        }finally{i.runOnMainSync(chart::finish);backup.cleanup();c.deleteDatabase(TypedFixtureStore.DB);}
    }
}
