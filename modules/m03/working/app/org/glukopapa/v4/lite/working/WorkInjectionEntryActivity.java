package org.glukopapa.v4.lite.working;

import android.app.AlertDialog;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.view.View;
import java.security.MessageDigest;
import java.util.HexFormat;
import android.text.InputFilter;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A user-selected association between recorded facts, not a dosing decision. */
public final class WorkInjectionEntryActivity extends WorkEntryActivity {
    private static final int PICK_MEAL=303;
    private static final String CORE="org.glukopapa.v4.lite.core";
    private static final String ACTION="org.glukopapa.v4.lite.core.action.PICK_MEAL_LINK";
    private static final String RESULT_ID="org.glukopapa.v4.lite.core.extra.MEAL_LINK_ID";
    private static final ComponentName CORE_PICKER=new ComponentName(CORE,
        "org.glukopapa.v4.lite.working.WorkMealLinkPickerActivity");
    private Button link,chooseInCore;
    private boolean waitingForCore,pickerAvailable,mealFromCore,needsLinkDecision;
    private String meal;
    private AlertDialog picker;
    private static final class RetainedForm {
        private UnsubmittedFields fields;
        private String meal;
        private final boolean fromCore,reselect;
        private RetainedForm(UnsubmittedFields fields,String meal,boolean fromCore,boolean reselect){
            this.fields=fields;this.meal=meal;this.fromCore=fromCore;this.reselect=reselect;
        }
        private void clear(){fields=null;meal=null;}
    }
    @Override public Object onRetainNonConfigurationInstance(){
        if(waitingForCore)return null;
        var fields=captureUnsubmittedFields();
        if(fields==null)return null;
        boolean lost=mealFromCore && !trustedCorePicker();
        return new RetainedForm(fields,lost?null:meal,mealFromCore && !lost,needsLinkDecision || lost);
    }
    @Override protected void onLocalAttemptChecked(boolean unlocked){
        if(!(getLastNonConfigurationInstance() instanceof RetainedForm retained))return;
        try{
            if(!unlocked || !inputUnlocked())return;
            restoreUnsubmittedFields(retained.fields);
            needsLinkDecision=retained.reselect || (retained.fromCore && !trustedCorePicker());
            if(needsLinkDecision){
                setModuleMessage("Связь с едой не восстановлена. Выберите запись заново или явно продолжите без связи.");
            }else{
                meal=retained.meal;mealFromCore=retained.fromCore;
            }
        }finally{retained.clear();}
    }
    @Override protected boolean unsubmittedReady(){return !needsLinkDecision;}
    private void setMeal(String id,boolean fromCore){
        meal=id;mealFromCore=fromCore;needsLinkDecision=false;updateEntryControls();
    }
    @Override protected WorkingFactProposalClient.Kind kind(){return WorkingFactProposalClient.Kind.INJECTION;}
    @Override protected String corePin(){return EntryCorePin.SHA;}
    @Override protected String injectionMealId(){return meal;}
    @Override protected void clearSource(){meal=null;mealFromCore=false;needsLinkDecision=false;}
    @Override protected void addModuleControls(LinearLayout container){
        link=new Button(this);link.setText("Связать с записью еды");container.addView(link);
        link.setOnClickListener(v->editLink());
        chooseInCore=new Button(this);
        chooseInCore.setText("Выбрать запись еды в CORE");
        chooseInCore.setFilterTouchesWhenObscured(true);
        chooseInCore.setVisibility(View.GONE);
        chooseInCore.setOnClickListener(v->pickInCore());
        container.addView(chooseInCore);
    }
    @Override protected void moduleBusyChanged(){
        if(link==null)return;
        link.setText(meal==null?"Связать с записью еды":"Изменить связь с едой");
        link.setEnabled(inputUnlocked() && !waitingForCore);
        if(chooseInCore!=null){
            chooseInCore.setVisibility(pickerAvailable?View.VISIBLE:View.GONE);
            chooseInCore.setEnabled(pickerAvailable && inputUnlocked() && !waitingForCore);
        }
    }
    @Override protected void onResume(){
        super.onResume();pickerAvailable=trustedCorePicker();moduleBusyChanged();
    }
    private boolean trustedCorePicker(){
        try {
            var pm=getPackageManager();
            var app=pm.getPackageInfo(CORE,PackageManager.PackageInfoFlags.of(
                PackageManager.GET_SIGNING_CERTIFICATES|PackageManager.GET_META_DATA));
            var info=pm.getActivityInfo(CORE_PICKER,PackageManager.ComponentInfoFlags.of(0));
            var owner=app.applicationInfo;
            var certs=app.signingInfo==null?null:app.signingInfo.getApkContentsSigners();
            if(!CORE.equals(app.packageName) || owner==null || !owner.enabled || owner.metaData==null
                || !owner.metaData.getBoolean("org.glukopapa.v4.lite.functionalLedgerV2")
                || certs==null || certs.length!=1
                || !corePin().equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certs[0].toByteArray())))
                || !CORE_PICKER.getClassName().equals(info.name) || !CORE.equals(info.packageName)
                || !info.enabled || !info.exported || info.targetActivity!=null || info.applicationInfo==null
                || !info.applicationInfo.enabled || info.applicationInfo.uid!=owner.uid)return false;
            var names=pm.getPackagesForUid(owner.uid);
            return names!=null && names.length==1 && CORE.equals(names[0]);
        }catch(PackageManager.NameNotFoundException|java.security.NoSuchAlgorithmException|RuntimeException unavailable){return false;}
    }
    private void pickInCore(){
        if(!inputUnlocked() || waitingForCore || picker!=null || !trustedCorePicker())return;
        waitingForCore=true;moduleBusyChanged();
        try{
            var options=ActivityOptions.makeBasic();
            options.setShareIdentityEnabled(true);
            startActivityForResult(new Intent(ACTION).setComponent(CORE_PICKER),PICK_MEAL,options.toBundle());
        }catch(RuntimeException unavailable){
            waitingForCore=false;pickerAvailable=false;moduleBusyChanged();
            setModuleMessage("Выбор в CORE недоступен. Укажите код вручную при необходимости.");
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK_MEAL || !waitingForCore)return;
        waitingForCore=false;
        try {
            if(result!=RESULT_OK || !inputUnlocked() || !trustedCorePicker() || data==null
                || data.getAction()!=null || data.getData()!=null || data.getClipData()!=null || data.getExtras()==null
                || !data.getExtras().keySet().equals(java.util.Set.of(RESULT_ID)))return;
            var id=data.getStringExtra(RESULT_ID);
            if(id==null || !id.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"))return;
            setMeal(id,true);
            setModuleMessage("Запись еды выбрана в CORE. Связь будет проверена при сохранении.");
        }catch(RuntimeException invalid){/* no selection is applied */}
        finally{moduleBusyChanged();}
    }
    private void editLink(){
        if(!inputUnlocked() || waitingForCore || picker!=null)return;
        var layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
        var explanation=new TextView(this);
        explanation.setText("Необязательно. Код указан в CORE → Подробности записей → Еда. Приложение не подбирает еду по времени.");
        layout.addView(explanation);
        var text=new EditText(this);text.setSingleLine(true);text.setSaveEnabled(false);
        text.setHint("Код записи еды");text.setContentDescription("Поле кода еды");
        text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
        text.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        layout.addView(text);
        if(meal!=null)text.setText(meal);
        var title=new TextView(this);layout.addView(title);
        var builder=new AlertDialog.Builder(this).setTitle("Явная связь с едой").setView(layout)
            .setNegativeButton("Отмена",null).setPositiveButton("Указать связь",null);
        if(meal!=null || needsLinkDecision)builder.setNeutralButton(needsLinkDecision?"Без связи":"Убрать связь",(d,w)->{
            if(inputUnlocked()){setMeal(null,false);setModuleMessage("Запись еды не связана.");}
        });
        var next=builder.create();picker=next;
        next.setOnDismissListener(d->{text.getText().clear();if(picker==next)picker=null;});
        if(next.getWindow()!=null)next.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        next.show();
        var save=next.getButton(AlertDialog.BUTTON_POSITIVE);save.setFilterTouchesWhenObscured(true);
        save.setOnClickListener(v->{
            if(!inputUnlocked()){next.dismiss();return;}
            var id=text.getText().toString().strip().toLowerCase(java.util.Locale.ROOT);
            if(!id.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")){
                title.setText("Введите полный код записи.");return;
            }
            setMeal(id,false);setModuleMessage("Связь указана. CORE проверит код при сохранении.");
            moduleBusyChanged();next.dismiss();
        });
    }
    @Override protected void onStop(){
        if(picker!=null)picker.dismiss();
        super.onStop();
    }
}
