package org.glukopapa.v4.lite.working;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteException;
import android.net.Uri;
import android.os.BadParcelableException;
import android.os.Bundle;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import org.glukopapa.v4.lite.attempt.WorkAttemptBinding;
import static org.glukopapa.v4.lite.working.WorkingFactIntake.Operation;

/** Separate Android-16 trial port. It cannot commit a fact or promote an older draft. */
public final class WorkBoundAttemptProvider extends ContentProvider {
    private static final String ALIAS="gp4-v2-trial-attempt-hmac-v1";
    private static final Set<String> DRAFT=Set.of("profile","kind","occurred","fact");
    private static final Set<String> OFFER=Set.of("profile","kind","occurred","fact","request","draftDigest","proof");
    private static final Set<String> LOOKUP=Set.of("profile","request","draftDigest","proof");
    private boolean trial(){
        var host=getContext();
        return WorkBuildFeatures.BOUND_ATTEMPTS
            && WorkingOwnerState.recoveryFixtureAllowed(host,WorkBuildFeatures.FIRST_RESTORE)
            && "org.glukopapa.v4.lite.core".equals(host.getPackageName());
    }
    @Override public boolean onCreate() { return trial(); }
    @Override public Bundle call(String method,String arg,Bundle input) {
        if(!trial() || method==null || arg!=null || input==null)return code("DENIED");
        if(BoundCapabilities.METHOD.equals(method))return capabilities(input,false);
        if("pair.capabilities.v2".equals(method))return capabilities(input,true);
        if("pair.begin.v2".equals(method)||"pair.status.v2".equals(method))return localPair(method,input);
        if(!Set.of("issue.v2","offer.v2","lookup.v2").contains(method))return code("DENIED");
        var stage=WorkFactStageProvider.boundTrialService();
        if(stage==null)return code("UNAVAILABLE");
        try {
            String profile=input.getString("profile");
            if(!WorkingOwnerState.PROFILE.equals(profile))return code("DENIED");
            // Always use the true caller. Restored history cannot confer new identity or a grant.
            synchronized(WorkingOwnerState.RECORD_GRANTS_LOCK) {
                if("lookup.v2".equals(method)){
                    var lease=receiptScope(stage,profile);
                    if(lease==null)return code("DENIED");
                    if(!input.keySet().equals(LOOKUP))return code("INVALID");
                    var proof=proof(input);
                    var protectedAttempts=new WorkingProtectedAttempts(()->{
                        var current=receiptScope(stage,profile);
                        return lease.equals(current)?authority(current):null;
                    },KEYS);
                    var checked=protectedAttempts.lookup(authority(lease),proof);
                    if(checked.code()!=WorkingProtectedAttempts.Code.ACCEPTED)
                        return switch(checked.code()){
                            case NOT_CURRENT -> code("DENIED");
                            case MISSING_KEY,INVALID_PROOF -> code("RESTART");
                            default -> code("UNAVAILABLE");
                        };
                    var intake=new WorkingFactIntake((op,p,v)->{
                        var current=receiptScope(stage,p);
                        return lease.equals(current)?current:null;
                    },stage.boundTrialWriter(),Instant::now);
                    var result=intake.receipt(profile,1,proof.requestId().toString());
                    var reply=code(result.code().name());
                    if(result.code()==WorkingFactIntake.Code.OK){
                        reply.putString("id",result.id());reply.putLong("revision",result.revision());reply.putString("digest",result.digest());
                    }
                    return reply;
                }
                String kind=input.getString("kind");
                var op="MEAL".equals(kind)?Operation.COMMIT_MEAL:"INJECTION".equals(kind)?Operation.COMMIT_INJECTION:null;
                if(op==null)return code("INVALID");
                var auth=AndroidWorkingCaller.captureForFactReview(getContext(),stage.registry(),stage.boundTrialOwner(),op,profile,1);
                if(auth==null)return code("DENIED");
                var lease=auth.authorize(op,profile,1);
                if(lease==null)return code("DENIED");
                boolean fresh="issue.v2".equals(method);
                if(!input.keySet().equals(fresh?DRAFT:OFFER))return code("INVALID");
                String time=input.getString("occurred");byte[] bytes=input.getByteArray("fact");
                if(time==null || time.length()>30 || bytes==null || bytes.length>131_072)return code("INVALID");
                var when=Instant.parse(time);
                if(!when.toString().equals(time) || when.isAfter(Instant.now()))return code("INVALID");
                var decoded=WorkingFactPayload.decode(bytes);
                if(!WorkingFactPayload.supportedSubmission(decoded))return code("INVALID");
                if((op==Operation.COMMIT_MEAL)!=(decoded instanceof WorkingFactPayload.MealFact))return code("INVALID");
                var captured=authority(lease);
                var draft=new WorkingProtectedAttempts.CanonicalDraft(profile,captured.role(),when,bytes);
                var protectedAttempts=new WorkingProtectedAttempts(()->{
                    var current=auth.authorize(op,profile,1);
                    return lease.equals(current)?authority(current):null;
                },KEYS);
                if(fresh){
                    var outcome=protectedAttempts.issueFresh(captured,draft);
                    if(outcome.code()==WorkingProtectedAttempts.Code.NOT_CURRENT)return code("DENIED");
                    var issued=outcome.proof().orElse(null);
                    if(issued==null)return code("UNAVAILABLE");
                    var reply=code("ISSUED");
                    reply.putString("request",issued.requestId().toString());
                    reply.putString("draftDigest",issued.draftDigest());reply.putString("proof",issued.tag());
                    return reply;
                }
                var checked=protectedAttempts.reuse(captured,draft,proof(input));
                return switch(checked.code()){
                    case NOT_CURRENT -> code("DENIED");
                    case MISSING_KEY,INVALID_PROOF -> code("RESTART");
                    case UNAVAILABLE -> code("UNAVAILABLE");
                    case ACCEPTED -> code(stage.inbox().stageAccepted(auth,op,profile,1,
                        checked.proof().orElseThrow().requestId().toString(),when,draft.canonical()).name());
                };
            }
        }catch(BadParcelableException|DateTimeException|IllegalArgumentException e){return code("INVALID");}
        catch(SQLiteException|java.security.ProviderException e){return code("UNAVAILABLE");}
    }
    private record CapabilityPeer(WorkingIpcGate.Peer identity,long version,long lastUpdated,String apkPath){}
    private static final long REHEARSAL_TTL_MS=90_000;
    private PairRehearsal rehearsal;
    private record PairRehearsal(String token,long expires,CapabilityPeer meal,CapabilityPeer shot,
                                 java.util.Map<ConfirmedFactWriter.Role,String> confirmations){}

    // Local protected TEST coordinator only. There is no restore or write consumer of this state.
    private synchronized Bundle localPair(String method,Bundle input){
        if(!WorkBuildFeatures.FIRST_RESTORE || android.os.Binder.getCallingUid()!=android.os.Process.myUid())
            return code("DENIED");
        try{
            if("pair.begin.v2".equals(method)){
                if(!input.isEmpty())return code("INVALID");
                rehearsal=null;
                var meal=installedCapabilityPeer(ConfirmedFactWriter.Role.M02);
                var shot=installedCapabilityPeer(ConfirmedFactWriter.Role.M03);
                if(meal==null||shot==null||meal.identity().uid()==shot.identity().uid())return code("UNAVAILABLE");
                var token=UUID.randomUUID().toString().replace("-","");
                rehearsal=new PairRehearsal(token,android.os.SystemClock.elapsedRealtime()+REHEARSAL_TTL_MS,
                    meal,shot,new java.util.EnumMap<>(ConfirmedFactWriter.Role.class));
                var reply=code("WAITING");reply.putString("session",token);reply.putInt("peers",0);return reply;
            }
            if(!input.keySet().equals(Set.of("session")))return code("INVALID");
            var current=livePair(input.getString("session"));
            if(current==null)return code("INVALID_SESSION");
            int confirmed=current.confirmations().size();
            var reply=code(confirmed==2?"READY_DRY_RUN":"WAITING");reply.putInt("peers",confirmed);return reply;
        }catch(BadParcelableException|IllegalArgumentException e){return code("INVALID");}
    }

    private PairRehearsal livePair(String token){
        var current=rehearsal;
        if(current==null || !current.token().equals(token))return null;
        if(android.os.SystemClock.elapsedRealtime()>=current.expires()){
            rehearsal=null;return null;
        }
        var seenMeal=installedCapabilityPeer(ConfirmedFactWriter.Role.M02);
        var seenShot=installedCapabilityPeer(ConfirmedFactWriter.Role.M03);
        if(seenMeal==null || seenShot==null
            || !current.meal().equals(seenMeal) || !current.shot().equals(seenShot)){
            rehearsal=null;return null;
        }
        return current;
    }

    private synchronized boolean confirmPair(String token,ConfirmedFactWriter.Role role,CapabilityPeer caller,String nonce){
        var current=livePair(token);
        if(current==null || !caller.equals(role==ConfirmedFactWriter.Role.M02?current.meal():current.shot())
            || current.confirmations().containsKey(role)||current.confirmations().containsValue(nonce))return false;
        current.confirmations().put(role,nonce);return true;
    }

    private CapabilityPeer installedCapabilityPeer(ConfirmedFactWriter.Role role){
        var name=role==ConfirmedFactWriter.Role.M02?WorkingOwnerState.M02:WorkingOwnerState.M03;
        var pm=getContext().getPackageManager();
        try{
            var app=pm.getApplicationInfo(name,0);
            var peer=snapshotCapabilityPeer(pm,app.uid);
            return peer!=null && peer.identity().packageName().equals(name)
                && WorkFactStageProvider.pinned(role).equals(peer.identity().signerSha256())?peer:null;
        }catch(android.content.pm.PackageManager.NameNotFoundException|RuntimeException unavailable){
            // Package replacement can make PackageManager observations transiently unavailable.
            // An unobservable installation is not the frozen peer and invalidates the rehearsal.
            return null;
        }
    }
    /** Identity only: never reads the owner registry, advances the database or issues a grant. */
    private static CapabilityPeer observeCapabilityPeer(android.content.Context context){
        int uid=android.os.Binder.getCallingUid();
        if(uid<=0 || uid==android.os.Process.myUid())return null;
        return snapshotCapabilityPeer(context.getPackageManager(),uid);
    }
    private static CapabilityPeer snapshotCapabilityPeer(android.content.pm.PackageManager pm,int uid){
        var peer=AndroidWorkingCaller.observe(pm,uid);
        if(peer==null)return null;
        try{
            var pkg=pm.getPackageInfo(peer.packageName(),android.content.pm.PackageManager.PackageInfoFlags.of(
                android.content.pm.PackageManager.GET_META_DATA));
            if(pkg.applicationInfo==null || pkg.applicationInfo.uid!=uid || !pkg.applicationInfo.enabled
                || pkg.applicationInfo.sourceDir==null)return null;
            // Absence of the isolated bound mode vetoes an ordinary substitute. Presence is not
            // capability evidence: the role, real Binder UID, pinned signer and request must still match.
            var mode=pkg.applicationInfo.metaData;
            if(mode==null || !mode.getBoolean("org.glukopapa.v4.lite.internalAttemptV2"))return null;
            return peer.equals(AndroidWorkingCaller.observe(pm,uid))
                ?new CapabilityPeer(peer,pkg.getLongVersionCode(),pkg.lastUpdateTime,pkg.applicationInfo.sourceDir):null;
        }catch(android.content.pm.PackageManager.NameNotFoundException|SecurityException denied){return null;}
    }

    // Transport evidence only. No stage service, owner state, database, attempt key or write grant.
    private Bundle capabilities(Bundle input,boolean pairing){
        if(!WorkBuildFeatures.FIRST_RESTORE)return code("DENIED");
        try{
            String session=null;
            if(pairing){
                session=input.getString("session");
                if(session==null||!session.matches("[a-f0-9]{32}"))return code("INVALID");
                input=new Bundle(input);input.remove("session");
            }
            var request=BoundCapabilities.parse(input);
            if(request==null)return code("INVALID");
            var caller=observeCapabilityPeer(getContext());
            if(caller==null || caller.version()!=request.peerVersion())return code("DENIED");
            var role=switch(caller.identity().packageName()){
                case WorkingOwnerState.M02 -> ConfirmedFactWriter.Role.M02;
                case WorkingOwnerState.M03 -> ConfirmedFactWriter.Role.M03;
                default -> null;
            };
            if(role==null || !role.name().equals(request.role())
                || !WorkFactStageProvider.pinned(role).equals(caller.identity().signerSha256()))return code("DENIED");
            var pm=getContext().getPackageManager();
            long coreVersion=pm.getPackageInfo(getContext().getPackageName(),0).getLongVersionCode();
            if(coreVersion!=request.coreVersion() || !caller.equals(observeCapabilityPeer(getContext())))
                return code("DENIED");
            if(pairing&&!confirmPair(session,role,caller,request.challenge()))return code("DENIED");
            var reply=BoundCapabilities.reply(request);
            if(pairing)reply.putString("session",session);
            return reply;
        }catch(BadParcelableException|IllegalArgumentException e){return code("INVALID");}
        catch(android.content.pm.PackageManager.NameNotFoundException|SecurityException e){return code("DENIED");}
    }

    private WorkingFactIntake.Lease receiptScope(WorkFactStageProvider stage,String profile){
        return AndroidWorkingCaller.lookupScope(getContext(),stage.registry(),stage.boundTrialOwner(),profile,1);
    }
    private static WorkAttemptBinding.Authority authority(WorkingFactIntake.Lease l) {
        var role=l.role()==ConfirmedFactWriter.Role.M02?WorkAttemptBinding.Role.MEAL:WorkAttemptBinding.Role.INJECTION;
        return new WorkAttemptBinding.Authority(l.profile(),role,l.uid(),WorkFactStageProvider.pinned(l.role()),l.grant(),l.epoch());
    }
    private static WorkAttemptBinding.Proof proof(Bundle b){
        String id=b.getString("request");
        if(id==null||id.length()!=36)throw new IllegalArgumentException("Attempt ID required");
        UUID parsed=UUID.fromString(id);
        if(!parsed.toString().equals(id))throw new IllegalArgumentException("Invalid attempt ID");
        return new WorkAttemptBinding.Proof(parsed,b.getString("draftDigest"),b.getString("proof"));
    }
    private static final WorkingProtectedAttempts.Keys KEYS=new WorkingProtectedAttempts.Keys(){
        @Override public SecretKey forFresh()throws IOException,GeneralSecurityException{return key(true);}
        @Override public SecretKey existing()throws IOException,GeneralSecurityException{return key(false);}
    };
    private static SecretKey key(boolean issue) throws IOException,GeneralSecurityException {
        var store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        var found=store.getKey(ALIAS,null);
        if(found==null){
            if(!issue)return null;
            var generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                .setKeySize(256).setDigests(KeyProperties.DIGEST_SHA256).build());
            found=generator.generateKey();
        }
        if(!(found instanceof SecretKey key))throw new GeneralSecurityException("Attempt key unavailable");
        return key;
    }
    private static Bundle code(String status){var reply=new Bundle();reply.putString("code",status);return reply;}
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new UnsupportedOperationException();}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public String getType(Uri u){return null;}
}
