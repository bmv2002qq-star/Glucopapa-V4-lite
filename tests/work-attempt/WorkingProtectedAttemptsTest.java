package org.glukopapa.v4.lite.working;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.glukopapa.v4.lite.attempt.WorkAttemptBinding;
import org.glukopapa.v4.lite.attempt.WorkAttemptDraftFraming;
import static org.glukopapa.v4.lite.attempt.WorkAttemptBinding.*;
import static org.glukopapa.v4.lite.working.WorkingProtectedAttempts.Code.*;

public final class WorkingProtectedAttemptsTest {
    private static final Authority OWNER=new Authority("local-owner",Role.INJECTION,10104,"a".repeat(64),5,0);
    private static final Instant WHEN=Instant.parse("2026-12-08T09:00:00Z");
    private static final byte[] EXACT={0x00,0x07,(byte)0xff};
    private static final SecretKey ORIGINAL_KEY=new SecretKeySpec(new byte[32],"HmacSHA256");
    private static final class Keys implements WorkingProtectedAttempts.Keys {
        private SecretKey key=ORIGINAL_KEY;
        private int fresh,reads;
        private Runnable afterFresh=()->{},afterRead=()->{};
        private boolean unreadable;
        @Override public SecretKey forFresh()throws IOException{
            fresh++;afterFresh.run();
            if(unreadable)throw new IOException("Test only");
            return key;
        }
        @Override public SecretKey existing()throws IOException{
            reads++;afterRead.run();
            if(unreadable)throw new IOException("Test only");
            return key;
        }
    }
    private static void check(boolean yes,String why){if(!yes)throw new AssertionError(why);}
    private static WorkingProtectedAttempts.CanonicalDraft draft(Authority a){
        return new WorkingProtectedAttempts.CanonicalDraft(a.profile(),a.role(),WHEN,EXACT);
    }
    public static void main(String[] args)throws Exception {
        var live=new AtomicReference<>(OWNER);
        var keys=new Keys();
        var coordinator=new WorkingProtectedAttempts(live::get,keys);
        var payload=EXACT.clone();
        var input=new WorkingProtectedAttempts.CanonicalDraft(OWNER.profile(),OWNER.role(),WHEN,payload);
        payload[0]=42;input.canonical()[1]=17;
        check(input.canonical()[0]==0 && input.canonical()[1]==7,"Frozen canonical bytes");
        var signed=coordinator.issueFresh(OWNER,input).proof().orElseThrow();
        var exactDigest=WorkAttemptDraftFraming.digest(OWNER.profile(),OWNER.role().name(),WHEN.toString(),EXACT);
        check(signed.draftDigest().equals(exactDigest)
            && new WorkAttemptBinding(ORIGINAL_KEY).accepts(OWNER,signed,exactDigest),"Original framing/proof interoperability");
        check(coordinator.reuse(OWNER,input,signed).proof().orElseThrow()==signed && keys.fresh==1 && keys.reads==1,
            "Reuse the exact proof; never call fresh accessor");
        check(!coordinator.issueFresh(OWNER,input).proof().orElseThrow().requestId().equals(signed.requestId()),"Distinct explicit fresh ID");
        check(coordinator.reuse(OWNER,input,new Proof(UUID.randomUUID(),signed.draftDigest(),signed.tag())).proof().isEmpty(),
            "Different request ID denied");
        check(coordinator.reuse(OWNER,input,null).code()==INVALID_PROOF,"Missing proof never becomes a fresh attempt");

        var altered=new WorkingProtectedAttempts.CanonicalDraft(OWNER.profile(),OWNER.role(),WHEN,new byte[]{0,7,1});
        var shifted=new WorkingProtectedAttempts.CanonicalDraft(OWNER.profile(),OWNER.role(),WHEN.plusSeconds(1),EXACT);
        check(coordinator.reuse(OWNER,altered,signed).proof().isEmpty() && coordinator.reuse(OWNER,shifted,signed).proof().isEmpty(),
            "Payload/time changes denied");
        var alternatives=new Authority[]{
            new Authority("other",OWNER.role(),OWNER.uid(),OWNER.signer(),OWNER.grant(),0),
            new Authority(OWNER.profile(),Role.MEAL,OWNER.uid(),OWNER.signer(),OWNER.grant(),0),
            new Authority(OWNER.profile(),OWNER.role(),OWNER.uid()+1,OWNER.signer(),OWNER.grant(),0),
            new Authority(OWNER.profile(),OWNER.role(),OWNER.uid(),"b".repeat(64),OWNER.grant(),0),
            new Authority(OWNER.profile(),OWNER.role(),OWNER.uid(),OWNER.signer(),OWNER.grant()+2,0),
            new Authority(OWNER.profile(),OWNER.role(),OWNER.uid(),OWNER.signer(),OWNER.grant(),1)};
        for(var changed:alternatives){
            int issues=keys.fresh, reads=keys.reads;
            live.set(changed);
            check(coordinator.issueFresh(OWNER,input).proof().isEmpty() && coordinator.reuse(OWNER,input,signed).proof().isEmpty()
                && keys.fresh==issues && keys.reads==reads,"Stale capture denied before fetching key: "+changed);
            check(coordinator.reuse(changed,draft(changed),signed).proof().isEmpty() && keys.fresh==issues,
                "Even a fresh capture cannot rebind old proof: "+changed);
        }
        var later=alternatives[alternatives.length-1];
        live.set(later);
        var freshHere=coordinator.issueFresh(later,draft(later)).proof().orElseThrow();
        check(!freshHere.requestId().equals(signed.requestId()) && coordinator.reuse(later,draft(later),freshHere).proof().isPresent(),
            "Explicitly new, authorized attempt can use current epoch");
        live.set(OWNER);
        int issues=keys.fresh;
        keys.key=null;
        check(coordinator.reuse(OWNER,input,signed).code()==MISSING_KEY && keys.fresh==issues,"Absent authentic key never generated on reuse");
        check(coordinator.issueFresh(OWNER,input).proof().isEmpty(),"No proof when fresh key unavailable");
        keys.key=new SecretKeySpec(new byte[32],"AES");
        check(coordinator.reuse(OWNER,input,signed).code()==UNAVAILABLE,"Wrong algorithm denied");
        byte[] changedBytes=new byte[32];changedBytes[0]=1;
        keys.key=new SecretKeySpec(changedBytes,"HmacSHA256");
        check(coordinator.reuse(OWNER,input,signed).code()==INVALID_PROOF,"Wrong signing key denied");
        keys.key=ORIGINAL_KEY;
        keys.unreadable=true;
        check(coordinator.issueFresh(OWNER,input).code()==UNAVAILABLE && coordinator.reuse(OWNER,input,signed).code()==UNAVAILABLE,"Unreadable key denied");
        keys.unreadable=false;
        keys.afterRead=()->live.set(later);
        check(coordinator.reuse(OWNER,input,signed).code()==NOT_CURRENT,"Revocation during key read denied");
        live.set(OWNER);
        keys.afterFresh=()->live.set(later);
        check(coordinator.issueFresh(OWNER,input).code()==NOT_CURRENT,"Epoch change during key acquisition yields no issued proof");
        keys.afterFresh=()->{};
        var resolutions=new java.util.concurrent.atomic.AtomicInteger();
        var fence=new WorkingProtectedAttempts(()->resolutions.incrementAndGet()==4?later:OWNER,keys);
        check(fence.issueFresh(OWNER,input).proof().isEmpty(),"Final authority check suppresses minted value");
        live.set(null);
        issues=keys.fresh;
        check(coordinator.issueFresh(OWNER,input).proof().isEmpty() && keys.fresh==issues,"Absent current grant denied before key");
        live.set(OWNER);
        keys.afterRead=()->{};
        check(coordinator.lookup(OWNER,signed).proof().orElseThrow()==signed && keys.fresh==issues,
            "Receipt lookup authenticates the existing proof, without issuing one");
        check(coordinator.lookup(OWNER,new Proof(signed.requestId(),"d".repeat(64),signed.tag())).code()==INVALID_PROOF,
            "Receipt lookup authenticates the embedded digest");
        live.set(later);
        check(coordinator.lookup(later,signed).code()==INVALID_PROOF,"Old proof denied under a new epoch");
        live.set(OWNER);
        keys.key=null;
        check(coordinator.lookup(OWNER,signed).code()==MISSING_KEY && keys.fresh==issues,
            "Receipt lookup must not generate an absent key");
        keys.key=ORIGINAL_KEY;
        keys.afterRead=()->live.set(later);
        check(coordinator.lookup(OWNER,signed).code()==NOT_CURRENT,"Revocation during receipt lookup denied");
        System.out.println("PASS explicit operation split, exact proof reuse, full authority match and closed key/epoch denial");
    }
}
