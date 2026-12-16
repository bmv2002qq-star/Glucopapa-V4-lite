package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowInsets;
import android.widget.*;

public final class CorePlateActivity extends Activity {
    static final String OPEN_FOOD_CATALOG="org.glukopapa.v4.lite.core.OPEN_FOOD_CATALOG";
    static final String OPEN_RESTAURANTS="org.glukopapa.v4.lite.core.OPEN_RESTAURANTS";
    private static final String TITLE="Моя тарелка";
    private static final String TITLE_WITH_PLAN="Моя тарелка (подтвердить для ввода инсулина)";
    private static final String[] TABS={"Каталог продуктов","Рестораны и кулинарии Гомеля","Свои БЖУ и калории"};
    private final Button[] tabs=new Button[TABS.length];
    private LinearLayout content;
    private int selected;
    private TextView draftCount,plateTitle;
    private long draftRead;
    private final java.util.concurrent.ExecutorService draftIo=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ExecutorService referenceIo=java.util.concurrent.Executors.newSingleThreadExecutor();
    private ReferenceFoodCatalogue references;
    private boolean referenceStarted, referenceFinished;
    private final String[] referenceQueries={"",""};
    private boolean ready(){return WorkLedgerMode.canStart(this)&&new WorkingOwnerState(this).ready();}
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        if(!ready()){finish();return;}
        var root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        entry(root,"Составить план еды",CoreMealPlanActivity.class,null);
        draftCount=new TextView(this);draftCount.setTextSize(16);draftCount.setSaveEnabled(false);
        draftCount.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(draftCount);
        var scroll=new ScrollView(this);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        var panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);scroll.addView(panel);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);
        root.setOnApplyWindowInsetsListener((v,i)->{
            var bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            root.setPadding(pad+bars.left,pad+bars.top,pad+bars.right,pad+bars.bottom);return i;
        });
        plateTitle=line(panel,TITLE,25,true);
        var strip=new LinearLayout(this);panel.addView(strip);
        for(int i=0;i<tabs.length;i++){
            int target=i;var tab=new Button(this);tabs[i]=tab;tab.setText(TABS[i]);tab.setTextSize(12);
            tab.setAllCaps(false);tab.setMinWidth(0);tab.setPadding(4,0,4,0);
            strip.addView(tab,new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f));
            tab.setOnClickListener(v->render(target));
        }
        content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);panel.addView(content);
        entry(panel,"Что есть в холодильнике дома",CorePantryActivity.class,null);
        setContentView(root);root.requestApplyInsets();
        int restored=saved==null?tabFor(getIntent()):saved.getInt("plate-tab",0);
        render(restored>=0&&restored<TABS.length?restored:0);
    }
    private static int tabFor(Intent intent){
        return OPEN_RESTAURANTS.equals(intent.getAction())?1:0;
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(!ready()){finish();return;}
        if(!OPEN_FOOD_CATALOG.equals(intent.getAction())&&!OPEN_RESTAURANTS.equals(intent.getAction()))return;
        setIntent(intent);
        render(tabFor(intent));
    }
    private void render(int next){
        selected=next;content.removeAllViews();
        for(int i=0;i<tabs.length;i++){
            tabs[i].setSelected(i==next);
            tabs[i].setStateDescription(i==next?"Выбрано":null);
        }
        if(next==0){
            referencePanel(content,0);
            entry(content,"Открыть свои продукты",CoreOwnedCatalogActivity.class,null);
            entry(content,"Избранные продукты",CoreOwnedCatalogActivity.class,CoreOwnedCatalogActivity.PLATE_FAVORITES);
            entry(content,"Восстановить каталог из копии",CoreCatalogImportActivity.class,null);
        }else if(next==1){
            referencePanel(content,1);
            line(content,"Можно завести свою карточку по этикетке или рецепту.",16,false);
            entry(content,"Добавить свой продукт",CoreOwnedCatalogActivity.class,CoreOwnedCatalogActivity.PLATE_CREATE);
        }else{
            line(content,"Состав на 100 г или 100 мл. Неизвестные значения можно оставить пустыми.",16,false);
            entry(content,"Добавить состав всей порции",CoreMealPlanActivity.class,CoreMealPlanActivity.OPEN_WHOLE_PORTION);
            entry(content,"Добавить свой продукт",CoreOwnedCatalogActivity.class,CoreOwnedCatalogActivity.PLATE_CREATE);
            entry(content,"Открыть свои продукты",CoreOwnedCatalogActivity.class,null);
        }
    }
    private void referencePanel(LinearLayout parent,int tab){
        if(!referenceStarted){
            referenceStarted=true;
            referenceIo.execute(()->{
                ReferenceFoodCatalogue loaded=null;
                try{loaded=ReferenceFoodCatalogue.load(getAssets());}
                catch(java.io.IOException|RuntimeException unavailable){}
                ReferenceFoodCatalogue result=loaded;
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed()||!ready())return;
                    references=result;referenceFinished=true;
                    if(selected<2)render(selected);
                });
            });
        }
        if(!referenceFinished){line(parent,"Загружаю справочник…",16,false);return;}
        if(references==null){line(parent,"Справочник недоступен в этой сборке.",16,false);return;}
        line(parent,"Справочные сведения не проверены. Аллергены неизвестны. Только просмотр.",16,false);
        var search=new EditText(this);
        search.setSingleLine(true);search.setSaveEnabled(false);
        search.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
        search.setHint(tab==0?"Название или категория":"Название блюда или заведения");
        search.setText(referenceQueries[tab]);
        parent.addView(search);
        var show=new Button(this);show.setText("Найти в справочнике");show.setFilterTouchesWhenObscured(true);
        parent.addView(show);
        var results=new LinearLayout(this);results.setOrientation(LinearLayout.VERTICAL);parent.addView(results);
        show.setOnClickListener(v->{
            if(!ready()){finish();return;}
            referenceQueries[tab]=search.getText().toString().strip();
            referenceResults(results,tab);
        });
        referenceResults(results,tab);
    }
    private void referenceResults(LinearLayout parent,int tab){
        parent.removeAllViews();
        var query=referenceQueries[tab];
        if(query.isEmpty()){line(parent,"Введите название для поиска.",15,false);return;}
        var matches=references.search(tab==1,query,21);
        if(matches.isEmpty()){line(parent,"Ничего не найдено.",15,false);return;}
        if(matches.size()>20)line(parent,"Первые 20 результатов. Можно уточнить запрос.",15,false);
        for(int i=0;i<Math.min(20,matches.size());i++){
            var row=matches.get(i);
            line(parent,row.name(),17,true);
            line(parent,tab==1?row.venueName():row.category(),15,false);
            line(parent,"Источник: "+row.source(),14,false);
        }
    }
    @Override protected void onResume(){
        super.onResume();
        if(!ready()){finish();return;}
        if(draftCount==null)return;
        long ticket=++draftRead;
        plateTitle.setText(TITLE);
        draftCount.setText("Читаю черновик плана…");
        draftIo.execute(()->{
            int count=-1;
            try(var plan=new PrivateMealPlan(this,WorkingOwnerState.PROFILE)){
                count=plan.load().rows().size();
            }catch(RuntimeException unavailable){}
            int savedRows=count;
            runOnUiThread(()->{
                if(ticket!=draftRead||isFinishing()||isDestroyed()||!ready())return;
                plateTitle.setText(savedRows>0?TITLE_WITH_PLAN:TITLE);
                draftCount.setText(savedRows<0?"Черновик плана недоступен.":"Строк в черновике плана: "+savedRows);
            });
        });
    }
    @Override protected void onPause(){draftRead++;super.onPause();}
    @Override protected void onDestroy(){draftIo.shutdownNow();referenceIo.shutdownNow();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle out){out.putInt("plate-tab",selected);super.onSaveInstanceState(out);}
    private TextView line(LinearLayout parent,String text,int size,boolean heading){
        var v=new TextView(this);v.setText(text);v.setTextSize(size);v.setAccessibilityHeading(heading);parent.addView(v);return v;
    }
    private void entry(LinearLayout p,String label,Class<? extends Activity> target,String action){
        var b=new Button(this);b.setText(label);b.setFilterTouchesWhenObscured(true);p.addView(b);
        b.setOnClickListener(v->{
            if(!ready()){finish();return;}
            var intent=new Intent(this,target);if(action!=null)intent.setAction(action);startActivity(intent);
        });
    }
}
