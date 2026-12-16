package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.security.MessageDigest;
import java.util.HexFormat;

public final class WorkCoreActivity extends Activity {
    private WorkingOwnerState owner;
    private TextView status,trialSchema,trialLegacyNotice,xdripSource;
    private CoreHomeNutrition homeNutrition;
    private HomeCgmStatus homeCgm;
    private Button profile, access, open, mealAccess, injectionAccess, reviewButton, backup;
    private final java.util.concurrent.ExecutorService factExecutor=java.util.concurrent.Executors.newSingleThreadExecutor();
    private android.app.AlertDialog reviewDialog;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);

        if(!WorkLedgerMode.canStart(this)){
            var blocked=new TextView(this);
            blocked.setText("Техническая сборка требует Android 16 и чистый профиль. Существующий журнал не изменён.");
            blocked.setPadding(24,72,24,24);
            setContentView(blocked);
            return;
        }
        owner=new WorkingOwnerState(this);
        var panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(18*getResources().getDisplayMetrics().density);
        panel.setPadding(pad,pad,pad,pad);
        panel.setOnApplyWindowInsetsListener((view,insets)->{
            var bars=insets.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
            view.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);
            return insets;
        });
        status=new TextView(this); panel.addView(status);
        if(WorkLedgerMode.V2 && !WorkLedgerMode.functional()){trialSchema=new TextView(this);panel.addView(trialSchema);}
        profile=button(panel,"Создать локальный профиль",()->{
            try (var ledger=new CoreFactLedger(this)) {
                if(!owner.initialize(ledger)) { status.setText("Не удалось сохранить профиль."); return; }
            } catch (RuntimeException e) { status.setText("Хранилище недоступно."); return; }
            refresh();
        });
        access=button(panel,"Разрешить журнал",()->{
            if (!owner.enabled() && !trusted()) { status.setText("Установите журнал с доверенной подписью."); return; }
            if(!owner.toggle()) { status.setText("Не удалось сохранить доступ."); return; }
            refresh();
        });
        access.setVisibility(android.view.View.GONE);
        open=button(panel,"Открыть журнал",()->{
            if(owner.ready())startActivity(new Intent(this,WorkJournalDetailsActivity.class)
                .setAction(WorkJournalDetailsActivity.READ_ONLY));
        });
        mealAccess=button(panel,"Разрешить предложения еды",()->toggleRecord(ConfirmedFactWriter.Role.M02));
        injectionAccess=button(panel,"Разрешить предложения инъекций",()->toggleRecord(ConfirmedFactWriter.Role.M03));
        reviewButton=button(panel,"Проверить предложение",this::review);
        if(WorkCorePeripheralMode.LEGACY_SURFACES)backup=button(panel,WorkLedgerMode.FILES?"Копия журнала V2":"Копия журнала",()->{
            if(!owner.ready())return;
            if(WorkLedgerMode.FILES)WorkLedgerMode.openFiles(this);
            else WorkCorePeripheralMode.openLegacyBackup(this);
        });
        if(WorkCorePeripheralMode.LEGACY_SURFACES && WorkBuildFeatures.UPDATE_UI) {
            button(panel,"Проверить файл модуля",()->{
                if(owner.ready())WorkCorePeripheralMode.openFileInspector(this,false);
            });
        }
        button(panel,"Подробности записей",()->{
            if(owner.ready())startActivity(new Intent(this,WorkJournalDetailsActivity.class));
        });
        if(WorkLedgerMode.V2)button(panel,WorkLedgerMode.functional()?"Журнал: поправки":"Журнал V2: поправки",()->{
            if(owner.ready())WorkLedgerMode.openCorrections(this);
        });
        if(WorkLedgerMode.V2){
            trialLegacyNotice=new TextView(this);panel.addView(trialLegacyNotice);
        }

        if(WorkLedgerMode.functional()){
            xdripSource=new TextView(this);
            panel.addView(xdripSource);
        }

        if(WorkLedgerMode.functional()){
            if(WorkLedgerMode.FILES)button(panel,(WorkBuildFeatures.PERSONAL_RECOVERY||WorkBuildFeatures.STANDALONE_RESTORE)?"Восстановить из копии":"Проверка восстановления V2",()->{
                if(owner.ready() && hasWindowFocus())WorkLedgerMode.openFiles(this);
            });
            backup=button(panel,"Зашифрованная копия журнала",()->{
                if(owner.ready() && WorkLedgerMode.canStart(this) && hasWindowFocus())WorkLedgerMode.openExport(this);
            });
            backup.setFilterTouchesWhenObscured(true);
        }
        var homeTitle=new TextView(this);homeTitle.setText("Главная");homeTitle.setTextSize(25);
        panel.addView(homeTitle,0);
        var actionsTitle=new TextView(this);actionsTitle.setText("Состояние и действия");actionsTitle.setTextSize(18);
        panel.addView(actionsTitle,1);
        int firstAction=panel.indexOfChild(status)+1;
        var sourcePortal=button(panel,"Состояние источника xDrip",
            ()->startActivity(new Intent(this,WorkSourceStatusActivity.class)));
        panel.removeView(sourcePortal);panel.addView(sourcePortal,firstAction);
        panel.removeView(open);panel.addView(open,firstAction+1);
        if(WorkLedgerMode.functional())button(panel,"Записать съеденное",()->{
            if(owner.ready() && hasWindowFocus())startActivity(new Intent(this,CoreLocalMealActivity.class));
        });

        if(WorkLedgerMode.functional()){
            var injections=new TextView(this);injections.setText("Запись сделанной инъекции");
            injections.setAccessibilityHeading(true);panel.addView(injections);
            button(panel,"Записать РинФаст",()->openInjection(CoreLocalInjectionActivity.RECORD_RINFAST))
                .setFilterTouchesWhenObscured(true);
            button(panel,"Записать Левемир",()->openInjection(CoreLocalInjectionActivity.RECORD_LEVEMIR))
                .setFilterTouchesWhenObscured(true);
        }
        var planPortal=button(panel,"План еды",()->{
            if(owner.ready())startActivity(new Intent(this,CoreMealPlanActivity.class));
            else status.setText("Сначала создайте локальный профиль.");
        });
        panel.removeView(planPortal);panel.addView(planPortal,firstAction+2);
        var ownFoods=button(panel,"Мои продукты",()->{
            if(owner.ready())startActivity(new Intent(this,CoreOwnedCatalogActivity.class));
            else status.setText("Сначала создайте локальный профиль.");
        });
        panel.removeView(ownFoods);panel.addView(ownFoods,firstAction+3);
        var mealFlow=button(panel,"Инсулин и приём пищи",()->{
            if(owner.ready())startActivity(new Intent(this,CoreMealWorkflowActivity.class));
            else status.setText("Сначала создайте локальный профиль.");
        });
        panel.removeView(mealFlow);panel.addView(mealFlow,firstAction+4);
        var plate=button(panel,"Моя тарелка",()->{
            if(owner.ready())startActivity(new Intent(this,CorePlateActivity.class));
            else status.setText("Сначала создайте локальный профиль.");
        });
        panel.removeView(plate);panel.addView(plate,firstAction+2);
        var low=button(panel,"Низкий сахар",()->{
            if(owner.ready())startActivity(new Intent(this,CoreLowReferenceActivity.class));
            else status.setText("Сначала создайте локальный профиль.");
        });
        panel.removeView(low);panel.addView(low,firstAction+3);
        var high=button(panel,"Высокий сахар",()->{
            if(owner.ready())startActivity(new Intent(this,CoreHighContextActivity.class));
            else status.setText("Сначала создайте локальный профиль.");
        });
        panel.removeView(high);panel.addView(high,firstAction+4);
        homeNutrition=new CoreHomeNutrition(this,owner);
        panel.addView(homeNutrition,firstAction);
        homeCgm=new HomeCgmStatus(this);panel.addView(homeCgm,firstAction+1);
        if(WorkLedgerMode.functional())button(panel,"Настройки",()->{
            if(owner.ready())startActivity(new Intent(this,CoreSettingsActivity.class));
            else status.setText("Сначала создайте локальный профиль.");
        }).setFilterTouchesWhenObscured(true);
        else button(panel,"Модули",()->{
            if(owner.ready())startActivity(new Intent(this,PlanSummaryModuleActivity.class));
            else status.setText("Сначала создайте локальный профиль.");
        });
        button(panel,"Импорт черновика плана",()->{
            if(owner.ready())startActivity(new Intent(this,CorePlanImportActivity.class));
            else status.setText("Сначала создайте локальный профиль.");
        });
        button(panel,"Импорт каталога",()->{
            if(owner.ready())startActivity(new Intent(this,CoreCatalogImportActivity.class));
            else status.setText("Сначала создайте локальный профиль.");
        });
        var scroll=new android.widget.ScrollView(this);
        scroll.addView(panel);
        setContentView(scroll);
        panel.requestApplyInsets();
    }
    @Override protected void onResume() { super.onResume(); if(homeNutrition!=null)homeNutrition.start(); refresh(); }
    private void openInjection(String action){
        if(owner.ready()&&hasWindowFocus())
            startActivity(new Intent(this,CoreLocalInjectionActivity.class).setAction(action));
    }
    private Button button(LinearLayout parent,String text,Runnable action) {
        var b=new Button(this);b.setText(text);b.setOnClickListener(v->action.run());parent.addView(b);return b;
    }
    private void refresh() {
        if(owner==null)return;
        boolean ready=owner.ready(), enabled=owner.enabled();
        if(homeNutrition!=null)homeNutrition.refresh();
        if(homeCgm!=null)homeCgm.ownerChanged(ready);
        if(xdripSource!=null){
            xdripSource.setVisibility(ready?android.view.View.VISIBLE:android.view.View.GONE);
            if(ready)xdripSource.setText(WorkSourceStatusActivity.configuredAutoSource(this));
        }
        status.setText(!ready?"Локальный профиль не создан.":enabled?"Доступ к журналу разрешён.":"Доступ к журналу отключён.");
        profile.setEnabled(!ready);access.setEnabled(ready);if(backup!=null)backup.setEnabled(ready);
        boolean freezeLegacy=false;
        if(WorkLedgerMode.V2){
            if(ready)try(var ledger=new CoreFactLedger(this)){
                int schemaVersion=ledger.getReadableDatabase().getVersion();
                if(trialSchema!=null)trialSchema.setText("Испытательная схема журнала: "+schemaVersion);
                var head=ledger.head(WorkingOwnerState.PROFILE);
                freezeLegacy=head==null || head.epoch()!=0;
            }catch(RuntimeException unavailable){
                if(trialSchema!=null)trialSchema.setText("Испытательная схема журнала недоступна.");
                freezeLegacy=true;
            }
            trialLegacyNotice.setText(freezeLegacy
                ? "Старые версии модулей не могут отправлять записи или сверять квитанции в этом журнале. Журнал доступен отдельно."
                : "");
            trialLegacyNotice.setVisibility(freezeLegacy?android.view.View.VISIBLE:android.view.View.GONE);
        }
        access.setText(enabled?"Отключить журнал":"Разрешить журнал");
        open.setEnabled(ready);
        boolean mealPinned=!WorkPairPins.M02.isEmpty(), injectionPinned=!WorkPairPins.M03.isEmpty();
        mealAccess.setVisibility(mealPinned?android.view.View.VISIBLE:android.view.View.GONE);
        injectionAccess.setVisibility(injectionPinned?android.view.View.VISIBLE:android.view.View.GONE);
        reviewButton.setVisibility(mealPinned || injectionPinned?android.view.View.VISIBLE:android.view.View.GONE);
        var meal=ConfirmedFactWriter.Role.M02;var injection=ConfirmedFactWriter.Role.M03;
        mealAccess.setEnabled(ready);injectionAccess.setEnabled(ready);
        mealAccess.setText(owner.recordGrant(meal)==0?"Разрешить предложения еды":"Отключить предложения еды");
        injectionAccess.setText(owner.recordGrant(injection)==0?"Разрешить предложения инъекций":"Отключить предложения инъекций");
        reviewButton.setEnabled(ready && (owner.recordGrant(meal)>0 || owner.recordGrant(injection)>0));
    }
    private void toggleRecord(ConfirmedFactWriter.Role role) {
        String pin=WorkFactStageProvider.pinned(role);
        String pkg=role==ConfirmedFactWriter.Role.M02?WorkingOwnerState.M02:WorkingOwnerState.M03;
        if(owner.recordGrant(role)==0 && (pin.isEmpty() || !trusted(pkg,pin))) {
            status.setText("Установите модуль с доверенной подписью.");return;
        }
        if(!owner.toggleRecord(role)) { status.setText("Не удалось изменить разрешение.");return; }
        refresh();
    }
    private void review() {
        if(reviewDialog!=null && reviewDialog.isShowing()) return;
        var box=WorkFactStageProvider.inProcess();
        var offer=box==null?null:box.currentForNativeUi();
        if(offer==null) { status.setText("Нет предложения для подтверждения.");return; }
        reviewDialog=WorkingFactReviewDialog.show(this,offer.review(),offer.draft(),task->factExecutor.execute(()->{
            synchronized(WorkingOwnerState.RECORD_GRANTS_LOCK) { task.run(); }
        }),result->{
            box.dismissFromNativeUi(offer);
            status.setText(result.code()==WorkingFactIntake.Code.OK?"Факт сохранён.":
                result.code()==WorkingFactIntake.Code.CONFLICT?
                    "Новая запись не создана: по этому запросу уже есть запись. Проверьте исходную квитанцию в модуле.":
                result.code()==WorkingFactIntake.Code.UNAVAILABLE?"Сохранение не подтверждено. Проверьте Журнал.":
                result.rejectedMealLink()
                    ? "Инъекция не записана: связанная запись еды недоступна. Проверьте Журнал."
                    : "Факт не сохранён.");
        });
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==HomeCgmStatus.REQUEST && homeCgm!=null)homeCgm.accept(result,data);
    }
    @Override protected void onStop() {
        if(homeCgm!=null)homeCgm.clear();
        if(homeNutrition!=null)homeNutrition.stop();
        if(reviewDialog!=null) { reviewDialog.dismiss();reviewDialog=null; }
        super.onStop();
    }
    @Override protected void onDestroy() {
        if(homeNutrition!=null)homeNutrition.close();
        factExecutor.shutdownNow();super.onDestroy();
    }
    private boolean trusted() { return !WorkCorePeripheralMode.installBlocked(this) && trusted(WorkingOwnerState.M01,WorkPairPins.M01); }
    private boolean trusted(String packageName,String pin) {
        try {
            var p=getPackageManager().getPackageInfo(packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES));
            var s=p.signingInfo==null?null:p.signingInfo.getApkContentsSigners();
            return p.applicationInfo!=null && p.applicationInfo.enabled && s!=null && s.length==1
                && pin.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s[0].toByteArray())));
        } catch(PackageManager.NameNotFoundException | java.security.NoSuchAlgorithmException | SecurityException e) { return false; }
    }
}
