package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.WindowManager;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Invoked only in a native CORE activity, never from WebView or an exported intent. */
final class WorkingFactReviewDialog {
    private WorkingFactReviewDialog() {}
    static AlertDialog show(Activity activity,WorkingFactReview controller,WorkingFactReview.Draft draft,
            Executor executor,Consumer<WorkingFactIntake.Reply> onFinished) {
        if(draft==null || activity.isFinishing() || activity.isDestroyed() || !controller.visible(draft)) return null;
        var dialog=new AlertDialog.Builder(activity).setTitle("Подтвердить запись")
            .setMessage(describe(draft))
            .setNegativeButton("Отмена",(d,w)->controller.discard(draft))
            .setPositiveButton("Сохранить факт",(d,w)->{})
            .setOnDismissListener(d->controller.discard(draft))
            .create();
        var window=dialog.getWindow();
        if(window!=null) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        var save=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        save.setFilterTouchesWhenObscured(true);
        save.setOnClickListener(clicked->{
            if(activity.isFinishing() || activity.isDestroyed()) { dialog.dismiss(); return; }
            save.setEnabled(false);
            dialog.setCancelable(false);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            try {
                executor.execute(()->{
                    var result=controller.confirmFromNativeUi(draft);
                    activity.runOnUiThread(()->{
                        dialog.dismiss();
                        if(!activity.isFinishing() && !activity.isDestroyed()) onFinished.accept(result);
                    });
                });
            } catch(java.util.concurrent.RejectedExecutionException e) {
                controller.discard(draft); dialog.dismiss();
                if(!activity.isFinishing() && !activity.isDestroyed())
                    onFinished.accept(WorkingFactIntake.Reply.empty(WorkingFactIntake.Code.UNAVAILABLE));
            }
        });
        return dialog;
    }
    static String injectionClass(org.glukopapa.v4.lite.contract.FactCodec.InsulinClass insulinClass){
        return switch(insulinClass){case RAPID -> "Тип: быстрый";case BASAL -> "Тип: базальный";};
    }
    static String describe(WorkingFactReview.Draft draft) {
        var t=DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss").format(draft.occurred().atZone(ZoneId.systemDefault()));
        var text=new StringBuilder("Указанное время: ").append(t).append('\n');
        if(draft.data() instanceof WorkingFactPayload.MealFact m) {
            text.append("Приём пищи (факт)\n");
            for(var entry:m.meal().items()) text.append("• ").append(entry.productId()).append(": ")
                .append(entry.portion().toPlainString()).append(entry.unit().name().equals("G")?" г":" мл").append('\n');
        } else if(draft.data() instanceof WorkingFactPayload.InjectionFact i) {
            text.append("Уже сделанная инъекция\n").append(i.injection().medicationId())
                .append(": ").append(i.injection().recordedUnits().toPlainString()).append(" ед. (указано вручную)\n")
                .append(injectionClass(i.injection().insulinClass()));
            if(i.injection().mealFactId()!=null)text.append("\nКод связанной еды: ").append(i.injection().mealFactId());
        }
        return text.toString();
    }
}
