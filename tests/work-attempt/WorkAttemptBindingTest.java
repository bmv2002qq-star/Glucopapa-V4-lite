import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.glukopapa.v4.lite.attempt.WorkAttemptBinding;
import static org.glukopapa.v4.lite.attempt.WorkAttemptBinding.*;

public class WorkAttemptBindingTest {
    private static void check(boolean condition,String label){
        if(!condition)throw new AssertionError(label);
    }
    public static void main(String[] args)throws Exception{
        var key=new SecretKeySpec(new byte[32],"HmacSHA256");
        var engine=new WorkAttemptBinding(key);
        var digest="6".repeat(64);
        var signer="a".repeat(64);
        var old=new Authority("owner",Role.MEAL,10001,signer,11,0);
        var restored=new Authority("owner",Role.MEAL,10001,signer,11,1);
        var pending=engine.issue(old,digest);
        var pendingCopy=new Proof(pending.requestId(),pending.draftDigest(),pending.tag());
        check(new WorkAttemptBinding(key).accepts(old,pendingCopy,digest),"Unmodified attempt survives reopen");
        check(!engine.accepts(restored,pendingCopy,digest),"Restore cannot rebind pending attempt");
        check(!engine.accepts(old,pendingCopy,"7".repeat(64)),"Changed payload rejected");
        check(!engine.accepts(old,new Proof(UUID.randomUUID(),digest,pending.tag()),digest),"Changed request ID rejected");
        check(!engine.accepts(old,new Proof(pending.requestId(),digest,"f".repeat(64)),digest),"Altered proof rejected");
        check(!engine.accepts(old,null,digest),"Old drafts without a proof rejected");
        for(var changed:new Authority[]{
            new Authority("other",Role.MEAL,10001,signer,11,0),
            new Authority("owner",Role.INJECTION,10001,signer,11,0),
            new Authority("owner",Role.MEAL,10002,signer,11,0),
            new Authority("owner",Role.MEAL,10001,"b".repeat(64),11,0),
            new Authority("owner",Role.MEAL,10001,signer,12,0)
        })check(!engine.accepts(changed,pending,digest),"Wrong authority");
        var anotherKey=new byte[32];anotherKey[0]=1;
        check(!new WorkAttemptBinding(new SecretKeySpec(anotherKey,"HmacSHA256")).accepts(old,pending,digest),
            "CORE key replacement invalidates old proof");
        var fresh=engine.issue(restored,digest);
        check(!fresh.requestId().equals(pending.requestId()) && engine.accepts(restored,fresh,digest),
            "Same payload is possible only as a new CORE-minted attempt after restore");
        check(!engine.accepts(old,fresh,digest),"Future attempt doesn't travel back");
        System.out.println("PASS fixed attempt proof: exact draft, profile, role, UID, signer, grant, epoch, key and request ID; new restored-epoch attempt accepted");
    }
}
