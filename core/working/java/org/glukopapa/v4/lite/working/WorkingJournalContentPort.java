package org.glukopapa.v4.lite.working;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/** call-only adapter; registered explicitly by the selected build. */
public abstract class WorkingJournalContentPort extends ContentProvider {
    abstract WorkingJournalPort journal();
    boolean publishesAmendments(){return false;}
    boolean publishesChangeTag(){return false;}
    @Override public final Bundle call(String method, String arg, Bundle extras) {
        var result = new Bundle();
        boolean withNutrition="readPageWithNutrition.v1".equals(method);
        boolean snapshot=publishesChangeTag() && "checkSnapshot.v1".equals(method);
        if ((!snapshot && !withNutrition && !"readPage.v1".equals(method)) || arg != null || extras == null) {
            result.putString("code","DENIED");
            return result;
        }
        var port=journal();
        if (port==null) { result.putString("code","DENIED"); return result; }
        WorkingJournalPort.Reply reply;
        WorkingJournalReader.Nutrition nutrition=null;
        String changeTag=null;
        try {
            int api=extras.getInt("api",0), limit=extras.getInt("limit",0);
            String profile=extras.getString("profile"), from=extras.getString("from"), to=extras.getString("to");
            if(snapshot){
                var change=port.checkSnapshot(api,profile,extras.getString("changeTag"));
                result.putString("code",change.name());
                return result;
            }
            boolean tagged=publishesChangeTag() && extras.getBoolean("wantChangeTag",false);
            if(withNutrition && extras.containsKey("cursor")){
                result.putString("code","BAD_QUERY");
                return result;
            }
            if(tagged){
                var view=port.readTagged(api,profile,from,to,limit,extras.getString("cursor"),withNutrition);
                reply=view.page();nutrition=view.nutrition();changeTag=view.changeTag();
            }else if(withNutrition){
                var view=port.readWithNutrition(api,profile,from,to,limit);
                reply=view.page();nutrition=view.nutrition();
            } else {
                reply=port.read(api,profile,from,to,limit,extras.getString("cursor"));
            }
        } catch (android.os.BadParcelableException | ClassCastException e) {
            result.putString("code","BAD_QUERY");
            return result;
        }
        result.putString("code",reply.code().name());
        if (reply.code() == WorkingJournalPort.Code.OK) {
            int n = reply.entries().size();
            String[] ids = new String[n], times = new String[n], kinds = new String[n];
            boolean[] amended=publishesAmendments() && extras.getBoolean("rowAmendment",false) ? new boolean[n] : null;
            for (int i=0;i<n;i++) {
                var entry = reply.entries().get(i);
                ids[i]=entry.id(); times[i]=entry.occurred().toString(); kinds[i]=entry.kind();
                if(amended!=null)amended[i]=entry.amended();
            }
            result.putStringArray("ids",ids);
            result.putStringArray("occurred",times);
            result.putStringArray("kind",kinds);
            if(amended!=null)result.putBooleanArray("amended",amended);
            if (reply.next()!=null) result.putString("next",reply.next());
            if (nutrition!=null) result.putBundle("nutrition",nutritionBundle(nutrition));
            if (changeTag!=null) result.putString("changeTag",changeTag);
        }
        return result;
    }
    private static Bundle nutritionBundle(WorkingJournalReader.Nutrition n) {
        var result=new Bundle();
        result.putBoolean("tooMany",n.tooMany());
        if(!n.tooMany()) {
            result.putInt("meals",n.meals());
            result.putStringArray("totals",new String[]{decimal(n.carbs()),decimal(n.protein()),decimal(n.fat()),decimal(n.energy())});
            result.putIntArray("missing",new int[]{n.missing().carbs(),n.missing().protein(),n.missing().fat(),n.missing().energy()});
        }
        return result;
    }
    private static String decimal(java.math.BigDecimal n) { return n==null?null:n.toPlainString(); }
    @Override public final Cursor query(Uri u, String[] p, String s, String[] a, String sort) { throw unsupported(); }
    @Override public final Uri insert(Uri u, ContentValues v) { throw unsupported(); }
    @Override public final int update(Uri u, ContentValues v, String s, String[] a) { throw unsupported(); }
    @Override public final int delete(Uri u, String s, String[] a) { throw unsupported(); }
    @Override public final String getType(Uri u) { return null; }
    private static UnsupportedOperationException unsupported() { return new UnsupportedOperationException("Unsupported"); }
}
