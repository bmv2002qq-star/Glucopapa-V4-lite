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
    private String fixture;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        fixture=args==null?"":args.getString("fixture","");
        start();
    }

    private static AccessibilityNodeInfo field(AccessibilityNodeInfo node,String description) {
        if(node==null || !M03.contentEquals(node.getPackageName()==null?"":node.getPackageName()))return null;
        if(node.isEditable() && description.contentEquals(node.getContentDescription()==null?"":node.getContentDescription()))
            return node;
        for(int i=0;i<node.getChildCount();i++) {
            var found=field(node.getChild(i),description);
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
                case "comma" -> "1,5";
                default -> throw new IllegalArgumentException("Unknown fixture");
            };
            String description=fixture.equals("name")?"Поле названия":"Поле количества";
            var automation=getUiAutomation();
            for(int i=0;i<30;i++) {
                var node=field(automation.getRootInActiveWindow(),description);
                if(node!=null) {
                    var args=new Bundle();
                    args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text);
                    if(!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args))
                        throw new IllegalStateException("Native field rejected setting test text");
                    for(int j=0;j<30;j++) {
                        var reread=field(automation.getRootInActiveWindow(),description);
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
