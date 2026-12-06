package org.glukopapa.v4.lite.working;

import java.util.Set;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;
import static org.glukopapa.v4.lite.security.AccessPolicy.*;
import static org.glukopapa.v4.lite.working.WorkingIpcGate.*;
import static org.glukopapa.v4.lite.working.WorkingIpcGate.PortOfCall.*;

public final class WorkingIpcGateTest {
    static final int UID = 10_105, SELF = 10_101;
    static final String M01 = "org.glukopapa.v4.lite.m01", M02 = "org.glukopapa.v4.lite.m02",
        M03 = "org.glukopapa.v4.lite.m03", G0 = "org.glukopapa.v4.lite.g0.m01", SHA = "a".repeat(64);
    static int n;
    static Registry registered(Module module,String pkg,Domain domain,boolean enabled,Set<Port> caps) {
        return new Registry(module,pkg,SHA,domain,1,1,enabled,"p",caps);
    }
    static void expected(Decision d,int caller,Peer p,Registry r,PortOfCall op,String profile,int api) {
        var got = WorkingIpcGate.check(caller,SELF,ignored->p,ignored->r,op,profile,api);
        if (got!=d) throw new AssertionError(op+" expected "+d+" got "+got);
        n++;
    }
    public static void main(String[] args) {
        var read = registered(Module.M01,M01,Domain.WORK,true,Set.of(Port.READ_PAGE,Port.REQUEST_CORRECTION));
        var meal = registered(Module.M02,M02,Domain.WORK,true,Set.of(Port.SUBMIT_MEAL_FACT,Port.READ_PAGE,Port.LOOKUP_RECEIPT));
        var shot = registered(Module.M03,M03,Domain.WORK,true,Set.of(Port.SUBMIT_INJECTION_FACT,Port.LOOKUP_RECEIPT));
        var a = new Peer(UID,M01,SHA);var b = new Peer(UID,M02,SHA);var c = new Peer(UID,M03,SHA);
        expected(Decision.ALLOW,UID,a,read,READ_JOURNAL,"p",1);
        expected(Decision.ALLOW,UID,b,meal,CONFIRM_MEAL,"p",1);
        expected(Decision.ALLOW,UID,c,shot,CONFIRM_INJECTION,"p",1);
        expected(Decision.ALLOW,UID,c,shot,LOOKUP_OWN_RECEIPT,"p",1);
        expected(Decision.ALLOW,UID,b,meal,LOOKUP_OWN_RECEIPT,"p",1);
        expected(Decision.DENIED,UID,b,meal,READ_JOURNAL,"p",1);
        expected(Decision.DENIED,UID,a,read,LOOKUP_OWN_RECEIPT,"p",1);
        expected(Decision.DENIED,UID,c,shot,CONFIRM_MEAL,"p",1);
        expected(Decision.DENIED,UID,a,read,READ_JOURNAL,"other",1);
        expected(Decision.DENIED,UID,a,read,READ_JOURNAL,null,1);
        expected(Decision.DENIED,SELF,a,read,READ_JOURNAL,"p",1);
        expected(Decision.DENIED,UID,new Peer(UID+1,M01,SHA),read,READ_JOURNAL,"p",1);
        expected(Decision.DENIED,UID,new Peer(UID,M01,"b".repeat(64)),read,READ_JOURNAL,"p",1);
        expected(Decision.DENIED,UID,new Peer(UID,G0,SHA),registered(Module.M01,G0,Domain.WORK,true,Set.of(Port.READ_PAGE)),READ_JOURNAL,"p",1);
        expected(Decision.DENIED,UID,null,read,READ_JOURNAL,"p",1);
        expected(Decision.DENIED,UID,a,null,READ_JOURNAL,"p",1);
        expected(Decision.DENIED,UID,a,registered(Module.M01,M01,Domain.TEST,true,Set.of(Port.READ_PAGE)),READ_JOURNAL,"p",1);
        expected(Decision.DENIED,UID,a,registered(Module.M02,M01,Domain.WORK,true,Set.of(Port.READ_PAGE)),READ_JOURNAL,"p",1);
        expected(Decision.DENIED,UID,a,registered(Module.M01,M01,Domain.WORK,true,Set.of()),READ_JOURNAL,"p",1);
        expected(Decision.DISABLED,UID,a,registered(Module.M01,M01,Domain.WORK,false,Set.of(Port.READ_PAGE)),READ_JOURNAL,"p",1);
        expected(Decision.INCOMPATIBLE_API,UID,a,read,READ_JOURNAL,"p",2);
        System.out.println("Working IPC gate PASS: "+n+" cases");
    }
}
