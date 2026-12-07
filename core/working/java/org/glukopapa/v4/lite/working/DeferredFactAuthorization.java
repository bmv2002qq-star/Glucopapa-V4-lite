package org.glukopapa.v4.lite.working;

import org.glukopapa.v4.lite.security.AccessPolicy.Decision;
import static org.glukopapa.v4.lite.working.ConfirmedFactWriter.Role;
import static org.glukopapa.v4.lite.working.WorkingFactIntake.*;

/** Captures verified OS identity on Binder entry. Re-checks the same installed peer
 * and same active owner grant on the CORE UI/worker thread. No app-supplied UID or epoch. */
final class DeferredFactAuthorization implements Authorization {
    record Active(String profile,long epoch,long grant) {}
    interface OwnerState { Active current(Role role); }
    private final WorkingIpcGate.Peer pinned;
    private final int self;
    private final Operation op;
    private final Lease initial;
    private final WorkingIpcGate.SystemPeers peers;
    private final WorkingIpcGate.RegistryStore registry;
    private final OwnerState owner;
    private DeferredFactAuthorization(WorkingIpcGate.Peer pinned,int self,Operation op,Lease initial,
            WorkingIpcGate.SystemPeers peers,WorkingIpcGate.RegistryStore registry,OwnerState owner) {
        this.pinned=pinned;this.self=self;this.op=op;this.initial=initial;this.peers=peers;
        this.registry=registry;this.owner=owner;
    }

    static DeferredFactAuthorization capture(int caller,int self,Operation op,String profile,int api,
            WorkingIpcGate.SystemPeers peers,WorkingIpcGate.RegistryStore registry,OwnerState owner) {
        Role role=role(op);
        if(caller<=0 || self<=0 || caller==self || role==null || api!=1 || profile==null ||
            peers==null || registry==null || owner==null) return null;
        var os=peers.inspect(caller);
        if(os==null || os.uid()!=caller || !packageName(role).equals(os.packageName()) ||
            WorkingIpcGate.check(caller,self,u->u==caller?os:null,registry,port(op),profile,api)!=Decision.ALLOW)
            return null;
        var state=owner.current(role);
        if(state==null || !profile.equals(state.profile()) || state.grant()<=0 || state.epoch()<0 ||
            state.epoch()>CoreFactLedger.MAX_SAFE) return null;
        var auth=new DeferredFactAuthorization(os,self,op,new Lease(caller,profile,state.epoch(),role,state.grant()),
            peers,registry,owner);
        return auth.authorize(op,profile,api)==null?null:auth;
    }

    @Override public Lease authorize(Operation operation,String profile,int api) {
        if(operation!=op || api!=1 || !initial.profile().equals(profile)) return null;
        var peer=peers.inspect(initial.uid());
        if(peer==null || peer.uid()!=pinned.uid() || !pinned.packageName().equals(peer.packageName()) ||
            !pinned.signerSha256().equals(peer.signerSha256())) return null;
        if(WorkingIpcGate.check(initial.uid(),self,u->u==peer.uid()?peer:null,registry,port(op),profile,api)!=Decision.ALLOW)
            return null;
        var state=owner.current(initial.role());
        if(state==null || !profile.equals(state.profile()) || state.epoch()!=initial.epoch() || state.grant()!=initial.grant())
            return null;
        return initial;
    }

    private static Role role(Operation op) {
        if(op==Operation.COMMIT_MEAL) return Role.M02;
        if(op==Operation.COMMIT_INJECTION) return Role.M03;
        return null;
    }
    private static String packageName(Role role) {
        return role==Role.M02?"org.glukopapa.v4.lite.m02":"org.glukopapa.v4.lite.m03";
    }
    private static WorkingIpcGate.PortOfCall port(Operation op) {
        return op==Operation.COMMIT_MEAL?WorkingIpcGate.PortOfCall.CONFIRM_MEAL:WorkingIpcGate.PortOfCall.CONFIRM_INJECTION;
    }
}
