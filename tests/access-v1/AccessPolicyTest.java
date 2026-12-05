import org.glukopapa.v4.lite.security.AccessPolicy;
import org.glukopapa.v4.lite.security.AccessPolicy.*;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;
import java.util.EnumSet;
import java.util.Set;

public final class AccessPolicyTest {
    static final String A="a".repeat(64),B="b".repeat(64);
    static int count;
    static Identity id(Domain d) { return new Identity(1000,"org.synthetic",A,d); }
    static Registry registry(Module m,Domain d,Set<Port> caps) {
        return new Registry(m,"org.synthetic",A,d,1,1,true,"p",caps);
    }
    static Request req(Port p,Domain d) { return new Request(p,d,"p",1); }
    static void expect(Decision want,Identity i,Registry r,Request q) {
        Decision got=AccessPolicy.check(i,r,q);
        if(got!=want) throw new AssertionError("Expected "+want+" got "+got+" "+q);
        count++;
    }
    public static void main(String[] args) {
        var read=EnumSet.of(Port.REGISTRY_READ,Port.READ_SNAPSHOT,Port.READ_PAGE,Port.READ_CHANGES);
        for(Module m:Module.values()) {
            var expected=EnumSet.noneOf(Port.class);
            if(m!=Module.M00) expected.addAll(read);
            if(m==Module.M01 || m==Module.M02 || m==Module.M03) expected.addAll(Set.of(Port.REQUEST_CORRECTION,Port.LOOKUP_RECEIPT));
            if(m==Module.M01 || m==Module.M02 || m==Module.M06) expected.add(Port.READ_MODEL_RESULT);
            if(m==Module.M02 || m==Module.M04 || m==Module.M05 || m==Module.M06) expected.add(Port.EFFECTIVE_SETTINGS);
            if(m==Module.M02) expected.addAll(Set.of(Port.SUBMIT_MEAL_PLAN,Port.SUBMIT_MEAL_FACT));
            if(m==Module.M03) expected.add(Port.SUBMIT_INJECTION_FACT);
            if(m==Module.M04 || m==Module.M05 || m==Module.M06) expected.add(Port.PUBLISH_MODEL_RESULT);
            for(Domain d:Domain.values()) for(Port p:Port.values()) {
                boolean domainOk=!(m==Module.M06 && d!=Domain.TEST) && !((m==Module.M04 || m==Module.M05) && d==Domain.WORK);
                expect(expected.contains(p)&&domainOk?Decision.ALLOW:Decision.DENIED,
                    id(d),registry(m,d,EnumSet.allOf(Port.class)),req(p,d));
            }
        }
        var r=registry(Module.M01,Domain.TEST,Set.of(Port.READ_SNAPSHOT));
        var q=req(Port.READ_SNAPSHOT,Domain.TEST);
        expect(Decision.ALLOW,id(Domain.TEST),r,q);
        expect(Decision.DENIED,new Identity(1000,"org.other",A,Domain.TEST),r,q);
        expect(Decision.DENIED,new Identity(1000,"org.synthetic",B,Domain.TEST),r,q);
        expect(Decision.DENIED,new Identity(0,"org.synthetic",A,Domain.TEST),r,q);
        expect(Decision.DENIED,id(Domain.WORK),r,q);
        expect(Decision.DENIED,id(Domain.TEST),r,req(Port.READ_SNAPSHOT,Domain.WORK));
        expect(Decision.DENIED,id(Domain.TEST),r,new Request(Port.READ_SNAPSHOT,Domain.TEST,"other",1));
        expect(Decision.DENIED,id(Domain.TEST),r,req(Port.READ_PAGE,Domain.TEST));
        expect(Decision.DISABLED,id(Domain.TEST),new Registry(Module.M01,"org.synthetic",A,Domain.TEST,1,1,false,"p",r.capabilities()),q);
        expect(Decision.INCOMPATIBLE_API,id(Domain.TEST),new Registry(Module.M01,"org.synthetic",A,Domain.TEST,2,2,true,"p",r.capabilities()),q);
        expect(Decision.INCOMPATIBLE_API,id(Domain.TEST),r,new Request(Port.READ_SNAPSHOT,Domain.TEST,"p",2));
        expect(Decision.DENIED,null,r,q);
        expect(Decision.DENIED,id(Domain.TEST),null,q);
        expect(Decision.DENIED,id(Domain.TEST),r,null);
        System.out.println("PASS AccessPolicy "+count+"/"+count);
    }
}
