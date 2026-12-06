package org.glukopapa.v4.lite.working;

import java.util.regex.Pattern;
import org.glukopapa.v4.lite.security.AccessPolicy;
import static org.glukopapa.v4.lite.security.AccessPolicy.*;
import org.glukopapa.v4.lite.security.AccessPolicy.Module;

/** Default-deny policy limited to ports actually implemented by the working CORE. */
final class WorkingIpcGate {
    private static final Pattern PROFILE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    enum PortOfCall { READ_JOURNAL, CONFIRM_MEAL, CONFIRM_INJECTION, LOOKUP_OWN_RECEIPT }
    record Peer(int uid, String packageName, String signerSha256) {}
    interface SystemPeers { Peer inspect(int uid); }
    interface RegistryStore { Registry forPackage(String packageName); }

    private WorkingIpcGate() {}
    static Decision check(int callerUid, int selfUid, SystemPeers peers, RegistryStore registryStore,
                          PortOfCall operation, String requestedProfile, int api) {
        if (callerUid <= 0 || selfUid <= 0 || callerUid == selfUid || peers == null || registryStore == null ||
            operation == null || requestedProfile == null || !PROFILE.matcher(requestedProfile).matches())
            return Decision.DENIED;
        Peer peer = peers.inspect(callerUid);
        if (peer == null || peer.uid() != callerUid || peer.packageName() == null)
            return Decision.DENIED;
        Module known = switch (peer.packageName()) {
            case "org.glukopapa.v4.lite.m01" -> Module.M01;
            case "org.glukopapa.v4.lite.m02" -> Module.M02;
            case "org.glukopapa.v4.lite.m03" -> Module.M03;
            default -> null;
        };
        if (known == null) return Decision.DENIED;
        Registry registered = registryStore.forPackage(peer.packageName());
        if (registered == null || registered.domain() != Domain.WORK || registered.module() != known)
            return Decision.DENIED;
        Port needed = switch (operation) {
            case READ_JOURNAL -> known == Module.M01 ? Port.READ_PAGE : null;
            case CONFIRM_MEAL -> known == Module.M02 ? Port.SUBMIT_MEAL_FACT : null;
            case CONFIRM_INJECTION -> known == Module.M03 ? Port.SUBMIT_INJECTION_FACT : null;
            case LOOKUP_OWN_RECEIPT -> known == Module.M02 || known == Module.M03 ? Port.LOOKUP_RECEIPT : null;
        };
        if (needed == null) return Decision.DENIED;
        var identity = new Identity(peer.uid(), peer.packageName(), peer.signerSha256(), Domain.WORK);
        return AccessPolicy.check(identity,registered,new Request(needed,Domain.WORK,requestedProfile,api));
    }
}
