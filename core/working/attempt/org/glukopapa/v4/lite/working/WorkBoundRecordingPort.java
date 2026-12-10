package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.database.sqlite.SQLiteException;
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

/** Real epoch-bound recording transport. It can propose a fact, not confirm it. */
final class WorkBoundRecordingPort {
    private final Context host;
    private final String alias;
    private final java.util.function.IntFunction<java.util.function.BooleanSupplier> capture;
    private final WorkingProtectedAttempts.Keys keys=new WorkingProtectedAttempts.Keys(){
        @Override public SecretKey forFresh()throws IOException,GeneralSecurityException{return key(true);}
        @Override public SecretKey existing()throws IOException,GeneralSecurityException{return key(false);}
    };
    WorkBoundRecordingPort(Context host,String alias,java.util.function.IntFunction<java.util.function.BooleanSupplier> capture){
        this.host=java.util.Objects.requireNonNull(host);
        this.alias=java.util.Objects.requireNonNull(alias);
        this.capture=java.util.Objects.requireNonNull(capture);
    }
    private static final Set<String> DRAFT=Set.of("profile","kind","occurred","fact");
    private static final Set<String> OFFER=Set.of("profile","kind","occurred","fact","request","draftDigest","proof");
    private static final Set<String> LOOKUP=Set.of("profile","request","draftDigest","proof");

    Bundle call(String method,String arg,Bundle input){
        if(method==null || arg!=null || input==null)return code("DENIED");
        java.util.function.BooleanSupplier entryCurrent;
        try{
            entryCurrent=capture.apply(android.os.Binder.getCallingUid());
            if(entryCurrent==null || !entryCurrent.getAsBoolean())return code("DENIED");
        }catch(RuntimeException unavailable){return code("DENIED");}
        if(!Set.of("issue.v2","offer.v2","lookup.v2").contains(method))return code("DENIED");
        var stage=WorkFactStageProvider.boundTrialService();
        if(stage==null)return code("UNAVAILABLE");
        try {
            String profile=input.getString("profile");
            if(!WorkingOwnerState.PROFILE.equals(profile))return code("DENIED");
            // Always use the true caller. Restored history cannot confer new identity or a grant.
            synchronized(WorkingOwnerState.RECORD_GRANTS_LOCK) {
                if("lookup.v2".equals(method)){
                    var lease=receiptScope(stage,profile,entryCurrent);
                    if(lease==null)return code("DENIED");
                    if(!input.keySet().equals(LOOKUP))return code("INVALID");
                    var proof=proof(input);
                    var protectedAttempts=new WorkingProtectedAttempts(()->{
                        var current=receiptScope(stage,profile,entryCurrent);
                        return lease.equals(current)?authority(current):null;
                    },keys);
                    var checked=protectedAttempts.lookup(authority(lease),proof);
                    if(checked.code()!=WorkingProtectedAttempts.Code.ACCEPTED)
                        return switch(checked.code()){
                            case NOT_CURRENT -> code("DENIED");
                            case MISSING_KEY,INVALID_PROOF -> code("RESTART");
                            default -> code("UNAVAILABLE");
                        };
                    var intake=new WorkingFactIntake((op,p,v)->{
                        var current=receiptScope(stage,p,entryCurrent);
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
                var auth=AndroidWorkingCaller.captureForFactReview(host,stage.registry(),ownerFor(stage,entryCurrent),op,profile,1);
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
                },keys);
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
    private DeferredFactAuthorization.OwnerState ownerFor(WorkFactStageProvider stage,java.util.function.BooleanSupplier entryCurrent){
        var owner=stage.boundTrialOwner();
        return role->entryCurrent.getAsBoolean()?owner.current(role):null;
    }
    private WorkingFactIntake.Lease receiptScope(WorkFactStageProvider stage,String profile,java.util.function.BooleanSupplier entryCurrent){
        return AndroidWorkingCaller.lookupScope(host,stage.registry(),ownerFor(stage,entryCurrent),profile,1);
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
    private SecretKey key(boolean issue) throws IOException,GeneralSecurityException {
        var store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        var found=store.getKey(alias,null);
        if(found==null){
            if(!issue)return null;
            var generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
                .setKeySize(256).setDigests(KeyProperties.DIGEST_SHA256).build());
            found=generator.generateKey();
        }
        if(!(found instanceof SecretKey key))throw new GeneralSecurityException("Attempt key unavailable");
        return key;
    }
    private static Bundle code(String status){var reply=new Bundle();reply.putString("code",status);return reply;}
}
