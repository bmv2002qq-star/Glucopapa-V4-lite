package org.glukopapa.v4.lite.fixture.journalhead;

import android.app.Activity;
import android.app.Instrumentation;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import java.time.Instant;
import java.time.Duration;
import java.util.Set;

public final class JournalHeadProbe extends Instrumentation {
    private Bundle args;
    @Override public void onCreate(Bundle arguments){args=arguments;start();}
    @Override public void onStart(){
        var output=new Bundle();
        try{
            if(Build.VERSION.SDK_INT!=36 || !"ranchu".equals(Build.HARDWARE)
                || !"GP4_JOURNAL_HEAD".equals(args.getString("fixture")))throw new IllegalStateException("fixture only");
            var context=getTargetContext();
            if(!"org.glukopapa.v4.lite.m01".equals(context.getPackageName()))throw new IllegalStateException("wrong target");
            var bundle=new Bundle();
            bundle.putInt("api",1);
            bundle.putString("profile",args.getString("profile","local-owner"));
            String op=args.getString("op","");
            if("read".equals(op)){
                var now=Instant.now();
                bundle.putString("from",now.minus(Duration.ofDays(1)).toString());
                bundle.putString("to",now.plus(Duration.ofDays(1)).toString());
                bundle.putInt("limit",20);
                bundle.putBoolean("wantChangeTag",true);
            }else if("check".equals(op)){
                bundle.putString("changeTag",args.getString("tag"));
            }else throw new IllegalArgumentException("Unknown fixture operation");
            var reply=context.getContentResolver().call(Uri.parse("content://org.glukopapa.v4.lite.core.journal"),
                "read".equals(op)?"readPage.v1":"checkSnapshot.v1",null,bundle);
            if(reply==null)throw new AssertionError("No provider reply");
            String code=reply.getString("code");
            if(!Set.of("OK","DENIED","BAD_QUERY","CHANGED","UNCHANGED","UNAVAILABLE","RESTART").contains(code))
                throw new AssertionError("Unexpected status");
            output.putString("code",code);
            if("read".equals(op) && "OK".equals(code)){
                String tag=reply.getString("changeTag");
                if(tag==null || !tag.matches("[a-f0-9]{64}"))throw new AssertionError("Missing opaque stamp");
                output.putString("tag",tag);
            }else if(!reply.keySet().equals(Set.of("code"))){
                throw new AssertionError("Snapshot check or denied operation returned payload");
            }
            finish(Activity.RESULT_OK,output);
        }catch(Exception | AssertionError error){
            output.clear();output.putString("error",error.getClass().getSimpleName()+": "+error.getMessage());
            finish(Activity.RESULT_CANCELED,output);
        }
    }
}
