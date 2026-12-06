package org.glukopapa.v4.lite.g0.m01;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import org.glukopapa.v4.lite.contract.Probe;
public final class ProbeRunner extends Instrumentation {
    private boolean expectDenied,journal,typedJournal,correctedJournal,journalUi; 
    private String correction,voidIntent,replacementIntent;
    private boolean voidUi,correctionDetail,replacementIpc,historicalEditor,uiRecordJournal;
    private String meal,injection,pageMode,pageToken;
    private boolean freshUiRecordJournal;
    @Override public void onCreate(Bundle args) { super.onCreate(args); expectDenied="DENIED".equals(args.getString("expected")); journal="yes".equals(args.getString("journal")); typedJournal="yes".equals(args.getString("typedJournal")); correctedJournal="yes".equals(args.getString("correctedJournal")); journalUi="yes".equals(args.getString("journalUi")); correction=args.getString("correction"); voidIntent=args.getString("voidIntent"); replacementIntent=args.getString("replacementIntent"); voidUi="yes".equals(args.getString("voidUi")); correctionDetail="yes".equals(args.getString("correctionDetail")); replacementIpc="yes".equals(args.getString("replacementIpc")); historicalEditor="yes".equals(args.getString("historicalEditor")); uiRecordJournal="yes".equals(args.getString("uiRecordJournal")); freshUiRecordJournal="yes".equals(args.getString("freshUiRecordJournal")); meal=args.getString("meal"); injection=args.getString("injection"); pageMode=args.getString("pageMode");pageToken=args.getString("pageToken");start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Context context = getTargetContext();
            if(pageMode!=null){
                result.putString("detail",pageMode.startsWith("changes-")?JournalChangeIndexProof.run(context,pageMode.substring(8),pageToken):JournalPagesProof.run(context,pageMode,pageToken));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if(uiRecordJournal||freshUiRecordJournal){
                result.putString("detail",UiRecordJournalProof.run(context,meal,injection,freshUiRecordJournal?2:20,freshUiRecordJournal));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if(historicalEditor){
                result.putString("detail",HistoricalEditorProof.run(this,context,meal));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if(replacementIntent!=null){
                result.putString("detail",ReplacementIntentProof.run(context,replacementIntent,meal));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if(replacementIpc){
                result.putString("detail",ReplacementIpcProof.run(context,meal,injection));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if(correctionDetail){
                result.putString("detail",CorrectionDetailProof.run(context,meal,injection));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if(voidUi){
                result.putString("detail",JournalUiProof.voidUi(this,context,meal));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if(voidIntent!=null){
                result.putString("detail",VoidIntentProof.run(context,voidIntent,meal));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if(correction!=null){
                result.putString("detail",CorrectionIpcProof.run(context,correction,injection));
                result.putString("result","PASS");finish(Activity.RESULT_OK,result);return;
            }
            if(journalUi){
                result.putString("detail",JournalUiProof.run(this,context,expectDenied));
                result.putString("result","PASS");
                finish(Activity.RESULT_OK,result);return;
            }
            if(typedJournal||correctedJournal){
                String detail=correctedJournal?TypedJournalProof.corrected(context,meal,injection):TypedJournalProof.run(context,meal,injection);
                if(expectDenied)throw new IllegalStateException("Unexpected typed journal access");
                result.putString("detail",detail);
                result.putString("result","PASS");
                finish(Activity.RESULT_OK,result);return;
            }
            if(journal) {
                String count=JournalIpcProof.run(context);
                if(expectDenied) throw new IllegalStateException("Unexpected journal access");
                result.putString("count",count);
                result.putString("result","PASS");
                finish(Activity.RESULT_OK,result); return;
            }
            try (Cursor c = context.getContentResolver().query(Uri.parse(Probe.URI),null,null,null,null)) {
                if (expectDenied) throw new IllegalStateException("Unexpected access");
                if (c == null || !c.moveToFirst() || c.getInt(1) != Probe.API) throw new IllegalStateException("Invalid response");
                String marker = c.getString(0);
                java.util.UUID.fromString(marker);
                result.putString("marker", marker);
                result.putLong("moduleVersion", context.getPackageManager().getPackageInfo(context.getPackageName(),0).getLongVersionCode());
                result.putLong("coreVersion", context.getPackageManager().getPackageInfo(Probe.CORE,0).getLongVersionCode());
                result.putString("result", "PASS");
            }
            finish(Activity.RESULT_OK, result);
        } catch (SecurityException e) {
            result.putString("result", expectDenied ? "PASS" : "FAIL");
            result.putString("actual","DENIED");
            result.putString("reason",e.toString());
            finish(expectDenied ? Activity.RESULT_OK : Activity.RESULT_CANCELED,result);
        } catch (Exception e) {
            result.putString("result","FAIL");
            result.putString("error", e.toString());
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
