package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Module-side staging only. This does not authorize a native confirmation or save a fact. */
public final class WorkingFactProposalClient {
    private WorkingFactProposalClient() {}
    public enum Kind { MEAL, INJECTION }
    public enum State { STAGED, DENIED, INVALID, BUSY, RESTART, UNAVAILABLE }
    public record CoreEndpoint(String authority,String packageName,String signerSha256) {
        public CoreEndpoint {
            if(authority==null || !authority.matches("[a-z0-9.]{1,128}") ||
               packageName==null || !packageName.matches("[a-zA-Z0-9_.]{1,128}") ||
               signerSha256==null || !signerSha256.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Invalid CORE identity");
        }
    }
    record BoundProof(String digest,String tag) {
        BoundProof {
            if(digest==null || tag==null || !digest.matches("[a-f0-9]{64}") || !tag.matches("[a-f0-9]{64}"))
                throw new IllegalArgumentException("Malformed attempt proof");
        }
    }
    public static final class Draft {
        private final Kind kind;
        private final String requestId,profile;
        private final Instant occurred;
        private final byte[] canonical;
        private final BoundProof proof;
        private Draft(Kind k,String id,String p,Instant when,byte[] bytes) {this(k,id,p,when,bytes,null);}
        private Draft(Kind k,String id,String p,Instant when,byte[] bytes,BoundProof binding) {
            kind=Objects.requireNonNull(k);
            if(id==null || !id.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}") ||
               p==null || !p.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}") || when==null ||
               !when.toString().matches("(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:.]+Z") ||
               bytes==null || bytes.length>131_072) throw new IllegalArgumentException("Invalid draft envelope");
            if(binding!=null && UUID.fromString(id).version()!=4)throw new IllegalArgumentException("Expected CORE attempt ID");
            requestId=id;profile=p;occurred=when;canonical=bytes.clone();proof=binding;
            boolean meal=WorkingFactPayload.decode(canonical) instanceof WorkingFactPayload.MealFact;
            if(meal!=(kind==Kind.MEAL)) throw new IllegalArgumentException("Draft type mismatch");
        }
        BoundProof proof(){return proof;}
        Draft checkedProof(String id,String digest,String tag){
            if(proof!=null)throw new IllegalStateException("Attempt cannot be renewed");
            return new Draft(kind,id,profile,occurred,canonical,new BoundProof(digest,tag));
        }
        public Kind kind() { return kind; }
        public String requestId() { return requestId; }
        public String profile() { return profile; }
        public Instant occurred() { return occurred; }
        public byte[] canonicalCopy() { return canonical.clone(); }
    }

    public static Draft meal(String profile,Instant occurred,FactCodec.Meal typed) {
        return new Draft(Kind.MEAL,UUID.randomUUID().toString(),profile,occurred,
            WorkingFactPayload.encode(new WorkingFactPayload.MealFact(typed)));
    }
    /** Recorded units must come from manual fact entry, not a dosing suggestion. */
    public static Draft injection(String profile,Instant occurred,FactCodec.Injection typed) {
        return new Draft(Kind.INJECTION,UUID.randomUUID().toString(),profile,occurred,
            WorkingFactPayload.encode(new WorkingFactPayload.InjectionFact(typed)));
    }
    /** Used after process restart; callers must keep the original private draft unchanged. */
    public static Draft restore(Kind kind,String requestId,String profile,Instant occurred,byte[] canonical) {
        return new Draft(kind,requestId,profile,occurred,canonical);
    }

    /** Off main thread. Only an exact approved CORE peer may receive a private draft. */
    public static State offer(Context context,CoreEndpoint target,Draft draft) {
        if(draft!=null&&draft.proof()!=null)return State.RESTART;
        if(context==null || target==null || draft==null || draft.proof()!=null) return State.INVALID;
        boolean own=draft.kind==Kind.MEAL && context.getPackageName().equals("org.glukopapa.v4.lite.m02") ||
            draft.kind==Kind.INJECTION && context.getPackageName().equals("org.glukopapa.v4.lite.m03");
        if(!own || android.os.Looper.myLooper()==android.os.Looper.getMainLooper()) return State.DENIED;
        try {
            if(!trusted(context.getPackageManager(),target)) return State.DENIED;
            Uri uri=new Uri.Builder().scheme("content").authority(target.authority()).build();
            try(var transport=context.getContentResolver().acquireUnstableContentProviderClient(uri)) {
                if(transport==null) return State.UNAVAILABLE;
                if(!trusted(context.getPackageManager(),target)) return State.DENIED;
                var b=new Bundle();
                b.putString("profile",draft.profile);b.putInt("api",1);b.putString("request",draft.requestId);
                b.putString("occurred",draft.occurred.toString());b.putByteArray("fact",draft.canonicalCopy());
                var reply=transport.call(draft.kind==Kind.MEAL?"offerMeal.v1":"offerInjection.v1",null,b);
                if(!trusted(context.getPackageManager(),target)) return State.DENIED;
                if(reply==null || reply.size()!=1) return State.UNAVAILABLE;
                return switch(reply.getString("code","")) {
                    case "STAGED" -> State.STAGED;case "DENIED" -> State.DENIED;case "INVALID" -> State.INVALID;
                    case "BUSY" -> State.BUSY;default -> State.UNAVAILABLE;
                };
            }
        } catch(SecurityException e) { return State.DENIED; }
        catch(android.os.RemoteException | android.os.BadParcelableException | IllegalArgumentException e) { return State.UNAVAILABLE; }
    }

    public enum ReceiptState { RECEIPT_FOUND, NOT_CONFIRMED, DENIED, RESTART, UNAVAILABLE }
    public record Receipt(ReceiptState state,String factId,long revision,String digest) {
        static Receipt absent(ReceiptState s) { return new Receipt(s,null,0,null); }
    }
    public static Receipt lookup(Context context,CoreEndpoint receipts,Draft draft) {
        if(draft!=null&&draft.proof()!=null)return Receipt.absent(ReceiptState.UNAVAILABLE);
        if(context==null || receipts==null || draft==null || draft.proof()!=null) return Receipt.absent(ReceiptState.UNAVAILABLE);
        boolean own=draft.kind==Kind.MEAL && context.getPackageName().equals("org.glukopapa.v4.lite.m02") ||
            draft.kind==Kind.INJECTION && context.getPackageName().equals("org.glukopapa.v4.lite.m03");
        if(!own || android.os.Looper.myLooper()==android.os.Looper.getMainLooper()) return Receipt.absent(ReceiptState.DENIED);
        try {
            if(!trusted(context.getPackageManager(),receipts)) return Receipt.absent(ReceiptState.DENIED);
            Uri uri=new Uri.Builder().scheme("content").authority(receipts.authority()).build();
            try(var transport=context.getContentResolver().acquireUnstableContentProviderClient(uri)) {
                if(transport==null) return Receipt.absent(ReceiptState.UNAVAILABLE);
                if(!trusted(context.getPackageManager(),receipts)) return Receipt.absent(ReceiptState.DENIED);
                var b=new Bundle();
                b.putInt("api",1);b.putString("profile",draft.profile);b.putString("request",draft.requestId);
                var reply=transport.call("lookup.v1",null,b);
                if(!trusted(context.getPackageManager(),receipts)) return Receipt.absent(ReceiptState.DENIED);
                if(reply==null) return Receipt.absent(ReceiptState.UNAVAILABLE);
                String code=reply.getString("code","");
                if("NOT_FOUND".equals(code) && reply.size()==1) return Receipt.absent(ReceiptState.NOT_CONFIRMED);
                if("DENIED".equals(code) && reply.size()==1) return Receipt.absent(ReceiptState.DENIED);
                if(!"OK".equals(code) || reply.size()!=4) return Receipt.absent(ReceiptState.UNAVAILABLE);
                String id=reply.getString("id"), digest=reply.getString("digest");
                long revision=reply.getLong("revision",0);
                if(id==null || !id.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}") ||
                    digest==null || !digest.matches("[a-f0-9]{64}") || revision<=0 || revision>9_007_199_254_740_991L)
                    return Receipt.absent(ReceiptState.UNAVAILABLE);
                return new Receipt(ReceiptState.RECEIPT_FOUND,id,revision,digest);
            }
        } catch(SecurityException e) { return Receipt.absent(ReceiptState.DENIED); }
        catch(android.os.RemoteException | android.os.BadParcelableException | IllegalArgumentException e) { return Receipt.absent(ReceiptState.UNAVAILABLE); }
    }

    static boolean openCoreHome(Activity activity,CoreEndpoint target) {
        if(!"org.glukopapa.v4.lite.core".equals(target.packageName()) ||
            !"org.glukopapa.v4.lite.core.offer".equals(target.authority()))return false;
        var component=new ComponentName(target.packageName(),"org.glukopapa.v4.lite.working.WorkCoreActivity");
        var pm=activity.getPackageManager();
        try {
            int uid=trustedUid(pm,target);
            if(uid<0)return false;
            var screen=pm.getActivityInfo(component,PackageManager.ComponentInfoFlags.of(0));
            if(!component.getPackageName().equals(screen.packageName) || !component.getClassName().equals(screen.name) ||
                !screen.enabled || !screen.exported || screen.targetActivity!=null || screen.applicationInfo==null ||
                !screen.applicationInfo.enabled || screen.applicationInfo.uid!=uid || trustedUid(pm,target)!=uid)return false;
            // Launch the home screen only: no extras, data, grants, or task flags.
            activity.startActivity(new Intent(Intent.ACTION_MAIN).setComponent(component));
            return true;
        } catch(PackageManager.NameNotFoundException | ActivityNotFoundException | SecurityException ex) { return false; }
    }

    static boolean trusted(PackageManager pm,CoreEndpoint e) {return trustedUid(pm,e)>=0;}

    private static int trustedUid(PackageManager pm,CoreEndpoint e) {
        try {
            var p=pm.resolveContentProvider(e.authority(),PackageManager.ComponentInfoFlags.of(0));
            if(p==null || !e.packageName().equals(p.packageName) || !e.authority().equals(p.authority) ||
                !p.enabled || !p.exported || p.grantUriPermissions || p.applicationInfo==null || !p.applicationInfo.enabled) return -1;
            var i=pm.getPackageInfo(e.packageName(),PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES));
            if(i.applicationInfo==null || p.applicationInfo.uid!=i.applicationInfo.uid || i.signingInfo==null) return -1;
            var signers=i.signingInfo.getApkContentsSigners();
            return signers!=null && signers.length==1 && e.signerSha256().equals(HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray()))) ? i.applicationInfo.uid : -1;
        } catch(PackageManager.NameNotFoundException | java.security.NoSuchAlgorithmException ex) { return -1; }
    }
}
