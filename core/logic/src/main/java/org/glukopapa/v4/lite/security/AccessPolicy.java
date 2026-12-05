package org.glukopapa.v4.lite.security;

import java.util.Set;
import java.util.regex.Pattern;

/** Pure, default-deny decision policy. Identity and registry MUST be built by trusted CORE, never deserialized from client claims. */
public final class AccessPolicy {
    private AccessPolicy() {}
    public enum Module { M00,M01,M02,M03,M04,M05,M06 }
    public enum Domain { WORK,TEST,RESEARCH }
    public enum Port { REGISTRY_READ, READ_SNAPSHOT, READ_PAGE, READ_CHANGES, EFFECTIVE_SETTINGS,
        SUBMIT_MEAL_PLAN, SUBMIT_MEAL_FACT, SUBMIT_INJECTION_FACT, REQUEST_CORRECTION,
        LOOKUP_RECEIPT, PUBLISH_MODEL_RESULT, READ_MODEL_RESULT }
    public enum Decision { ALLOW, DENIED, DISABLED, INCOMPATIBLE_API }
    public record Identity(int uid,String packageName,String signerSha256,Domain domain) {}
    public record Registry(Module module,String packageName,String signerSha256,Domain domain,
        int apiMin,int apiMax,boolean enabled,String profile,Set<Port> capabilities) {
        public Registry { capabilities=capabilities==null?Set.of():Set.copyOf(capabilities); }
    }
    public record Request(Port port,Domain domain,String profile,int apiMajor) {}
    private static final Pattern SHA=Pattern.compile("[a-f0-9]{64}");
    private static boolean text(String s) { return s!=null && !s.isBlank() && s.length()<=256; }
    private static boolean signer(String s) { return s!=null && SHA.matcher(s).matches(); }
    private static boolean allowed(Module m,Port p) {
        return switch(m) {
            case M00 -> false; // Internal CORE only, never an external IPC client.
            case M01 -> switch(p) {
                case REGISTRY_READ,READ_SNAPSHOT,READ_PAGE,READ_CHANGES,REQUEST_CORRECTION,LOOKUP_RECEIPT,READ_MODEL_RESULT -> true;
                default -> false;
            };
            case M02 -> switch(p) {
                case REGISTRY_READ,READ_SNAPSHOT,READ_PAGE,READ_CHANGES,EFFECTIVE_SETTINGS,SUBMIT_MEAL_PLAN,SUBMIT_MEAL_FACT,REQUEST_CORRECTION,LOOKUP_RECEIPT,READ_MODEL_RESULT -> true;
                default -> false;
            };
            case M03 -> switch(p) {
                case REGISTRY_READ,READ_SNAPSHOT,READ_PAGE,READ_CHANGES,SUBMIT_INJECTION_FACT,REQUEST_CORRECTION,LOOKUP_RECEIPT -> true;
                default -> false;
            };
            case M04,M05 -> switch(p) {
                case REGISTRY_READ,READ_SNAPSHOT,READ_PAGE,READ_CHANGES,EFFECTIVE_SETTINGS,PUBLISH_MODEL_RESULT -> true;
                default -> false;
            };
            case M06 -> switch(p) {
                case REGISTRY_READ,READ_SNAPSHOT,READ_PAGE,READ_CHANGES,EFFECTIVE_SETTINGS,PUBLISH_MODEL_RESULT,READ_MODEL_RESULT -> true;
                default -> false;
            };
        };
    }
    public static Decision check(Identity i,Registry r,Request q) {
        if(i==null || r==null || q==null || i.uid()<=0 || r.module()==null || i.domain()==null ||
            r.domain()==null || q.domain()==null || q.port()==null ||
            !text(i.packageName()) || !text(r.packageName()) || !signer(i.signerSha256()) || !signer(r.signerSha256()) ||
            !text(r.profile()) || !text(q.profile()) ||
            !i.packageName().equals(r.packageName()) || !i.signerSha256().equals(r.signerSha256()) ||
            i.domain()!=r.domain() || q.domain()!=r.domain() || !q.profile().equals(r.profile()))
            return Decision.DENIED;
        if(!r.enabled()) return Decision.DISABLED;
        if(r.apiMin()<1 || r.apiMax()<r.apiMin() || q.apiMajor()!=1 ||
            q.apiMajor()<r.apiMin() || q.apiMajor()>r.apiMax()) return Decision.INCOMPATIBLE_API;
        if(r.module()==Module.M06 && r.domain()!=Domain.TEST) return Decision.DENIED;
        if((r.module()==Module.M04 || r.module()==Module.M05) && r.domain()==Domain.WORK) return Decision.DENIED;
        if(q.port()==Port.PUBLISH_MODEL_RESULT && r.domain()==Domain.WORK) return Decision.DENIED;
        if(!allowed(r.module(),q.port()) || !r.capabilities().contains(q.port())) return Decision.DENIED;
        // ALLOW is only a port-level decision. Kind/owner, cursor, model, provenance, and payload checks remain mandatory.
        return Decision.ALLOW;
    }
}
