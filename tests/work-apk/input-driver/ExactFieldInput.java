package org.glukopapa.v4.lite.test.inputdriver;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

/** Disposable emulator only. Uses the native editable field, never an app storage interface. */
public final class ExactFieldInput extends Instrumentation {
    private static final String M03="org.glukopapa.v4.lite.m03";
    private static final String M02="org.glukopapa.v4.lite.m02";
    private String fixture;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        fixture=args==null?"":args.getString("fixture","");
        start();
    }

    private static AccessibilityNodeInfo field(AccessibilityNodeInfo node,String description,String packageName) {
        if(node==null || !packageName.contentEquals(node.getPackageName()==null?"":node.getPackageName()))return null;
        if(node.isEditable() && description.contentEquals(node.getContentDescription()==null?"":node.getContentDescription()))
            return node;
        for(int i=0;i<node.getChildCount();i++) {
            var found=field(node.getChild(i),description,packageName);
            if(found!=null)return found;
        }
        return null;
    }

    @Override public void onStart() {
        var result=new Bundle();
        try {
            if(Build.VERSION.SDK_INT!=36 || !"ranchu".equals(Build.HARDWARE))
                throw new IllegalStateException("Disposable emulator only");
            var text=switch(fixture) {
                case "name" -> "QARecord";
                case "mixed" -> "1x5";
                case "comma", "meal-comma", "meal-plan-comma", "meal-plate-comma" -> "1,5";
                case "meal-mixed" -> "1x5";
                case "meal-label-comma" -> "12,5";
                case "meal-label-excess" -> "1234567,12345678";
                case "meal-name" -> "QAMealRecord";
                case "meal-qty" -> "25";
                default -> throw new IllegalArgumentException("Unknown fixture");
            };
            String description=switch(fixture) {
                case "name", "meal-name" -> "Поле названия";
                case "meal-plan-comma" -> "Количество в плане";
                case "meal-plate-comma" -> "Съедено в составе 1";
                case "meal-label-comma", "meal-label-excess" -> "Углеводы на 100";
                default -> "Поле количества";
            };
            String packageName=fixture.startsWith("meal-")?M02:M03;
            var automation=getUiAutomation();
            for(int i=0;i<30;i++) {
                var node=field(automation.getRootInActiveWindow(),description,packageName);
                if(node!=null) {
                    var args=new Bundle();
                    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text);
                    if(!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args))
                        throw new IllegalStateException("Native field rejected setting test text");
                    for(int j=0;j<30;j++) {
                        var reread=field(automation.getRootInActiveWindow(),description,packageName);
                        if(reread!=null && text.contentEquals(reread.getText()==null?"":reread.getText())) {
                            result.putString("result","PASS");
                            finish(Activity.RESULT_OK,result);return;
                        }
                        SystemClock.sleep(100);
                    }
                    throw new IllegalStateException("Native text not preserved exactly");
                }
                SystemClock.sleep(100);
            }
            throw new IllegalStateException("Target field missing in native form");
        } catch(RuntimeException e) {
            result.putString("result","FAIL");result.putString("phase",e.getMessage());
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
