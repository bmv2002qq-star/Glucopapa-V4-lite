package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.Intent;
import android.os.SystemClock;
import android.widget.*;
import org.glukopapa.v4.lite.source.DisplaySourceStatus;

final class HomeCgmStatus extends LinearLayout {
    static final int REQUEST=3671;
    static final String ACTION="org.glukopapa.v4.lite.core.CGM_HOME_STATUS";
    static final String STATE="status", TIME="observed_elapsed", UNTIL="source_until_elapsed";
    private static final long DISPLAY_MS=30_000;
    private final Activity host;
    private final TextView status;
    private final Button launch;
    private long expectedEpoch=-1;
    private final Runnable reset=this::expire;
    HomeCgmStatus(Activity host){
        super(host);this.host=host;setOrientation(VERTICAL);
        status=new TextView(host);status.setSaveEnabled(false);addView(status);
        launch=new Button(host);launch.setText("Проверить xDrip для главной");
        launch.setFilterTouchesWhenObscured(true);addView(launch);
        launch.setOnClickListener(v->{
            if(!WorkLedgerMode.canStart(host)||!new WorkingOwnerState(host).ready())return;
            long epoch=epoch();
            if(epoch<0){clear();return;}
            expectedEpoch=epoch;
            host.startActivityForResult(new Intent(host,WorkSourceStatusActivity.class).setAction(ACTION),REQUEST);
        });
        clear();
    }
    private long epoch(){
        try(var ledger=new CoreFactLedger(host)){
            var head=ledger.head(WorkingOwnerState.PROFILE);return head==null?-1:head.epoch();
        }catch(RuntimeException unavailable){return -1;}
    }
    void ownerChanged(boolean ready){launch.setEnabled(ready);if(!ready){expectedEpoch=-1;clear();}}
    void accept(int result,Intent data){
        long epochExpected=expectedEpoch;expectedEpoch=-1;clear();
        if(result!=Activity.RESULT_OK||data==null||epochExpected<0||epoch()!=epochExpected||!new WorkingOwnerState(host).ready())return;
        long at=data.getLongExtra(TIME,-1),now=SystemClock.elapsedRealtime();
        final DisplaySourceStatus.State state;
        try{state=DisplaySourceStatus.State.valueOf(data.getStringExtra(STATE));}
        catch(IllegalArgumentException|NullPointerException invalid){return;}
        long delay=displayFor(state==DisplaySourceStatus.State.RECENT_DISPLAY_ONLY,at,data.getLongExtra(UNTIL,-1),now);
        if(delay<=0)return;
        String text=switch(state){
            case NOT_CONFIGURED->"источник не настроен";
            case ABSENT->"провайдер не найден";
            case IDENTITY_REJECTED,IDENTITY_CHANGED,INVALID_SAMPLE->"ответ отклонён";
            case READ_DENIED,UNAVAILABLE->"источник недоступен";
            case NO_SAMPLE->"ответ без показания";
            case FRESHNESS_UNKNOWN,STALE_DISPLAY_ONLY->"актуальность ответа не подтверждена";
            case RECENT_DISPLAY_ONLY->"ответ получен для просмотра";
        };
        status.setText("Последняя проверка xDrip: "+text+". История не проверена.");
        postDelayed(reset,delay);
    }
    static long displayFor(boolean recent,long at,long until,long now){
        if(at<0||at>now||now-at>=DISPLAY_MS)return 0;
        long own=DISPLAY_MS-(now-at);
        if(!recent)return own;
        if(until<=now || until-at>20_000)return 0;
        return Math.min(own,until-now);
    }
    private void expire(){status.setText("CGM: статус xDrip устарел. История не проверена.");}
    void clear(){removeCallbacks(reset);status.setText("CGM: проверка на главной ещё не выполнена.");}
}
