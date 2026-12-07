package org.glukopapa.v4.lite.working;

import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.glukopapa.v4.lite.security.AccessPolicy;
import static org.glukopapa.v4.lite.working.WorkingFactIntake.Operation;

public final class DeferredFactAuthorizationTest {
    private static final String M02="org.glukopapa.v4.lite.m02", SIGNER="a".repeat(64);
    private static void check(boolean pass) { if(!pass) throw new AssertionError("Denied or allowed the wrong grant"); }
    private static AccessPolicy.Registry registry(boolean enabled) {
        return new AccessPolicy.Registry(AccessPolicy.Module.M02,M02,SIGNER,AccessPolicy.Domain.WORK,1,1,enabled,
            "p",Set.of(AccessPolicy.Port.SUBMIT_MEAL_FACT));
    }
    public static void main(String[] args) {
        var real=new WorkingIpcGate.Peer(123,M02,SIGNER);
        var peer=new AtomicReference<>(real);
        var orig=new DeferredFactAuthorization.Active("p",3,7);
        var active=new AtomicReference<>(orig);
        var reg=new AtomicReference<>(registry(true));
        var op=Operation.COMMIT_MEAL;
        var view=DeferredFactAuthorization.capture(123,444,op,"p",1,uid->peer.get(),pkg->reg.get(),role->active.get());
        check(view!=null && view.authorize(op,"p",1).uid()==123);
        check(view.authorize(Operation.COMMIT_INJECTION,"p",1)==null);
        check(view.authorize(op,"other",1)==null);
        check(view.authorize(op,"p",2)==null);
        peer.set(new WorkingIpcGate.Peer(124,M02,SIGNER));
        check(view.authorize(op,"p",1)==null);
        peer.set(new WorkingIpcGate.Peer(123,M02,"b".repeat(64)));
        check(view.authorize(op,"p",1)==null);
        peer.set(null);
        check(view.authorize(op,"p",1)==null);
        peer.set(real);
        active.set(new DeferredFactAuthorization.Active("p",4,7));
        check(view.authorize(op,"p",1)==null);
        active.set(new DeferredFactAuthorization.Active("p",3,9));
        check(view.authorize(op,"p",1)==null);
        active.set(orig);
        reg.set(registry(false));
        check(view.authorize(op,"p",1)==null);
        reg.set(registry(true));
        check(DeferredFactAuthorization.capture(123,123,op,"p",1,uid->peer.get(),pkg->reg.get(),role->active.get())==null);
        check(DeferredFactAuthorization.capture(123,444,Operation.RECEIPT,"p",1,uid->peer.get(),pkg->reg.get(),role->active.get())==null);
        System.out.println("PASS 12/12 deferred writer authorization");
    }
}
