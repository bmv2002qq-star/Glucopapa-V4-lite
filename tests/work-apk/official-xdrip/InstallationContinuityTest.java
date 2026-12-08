package org.glukopapa.v4.lite.source;

import static org.glukopapa.v4.lite.source.XdripDisplayContract.*;

public final class InstallationContinuityTest {
    private static final String SIGNER="a".repeat(64);
    private static final Pin PIN=new Pin(DEFAULT_PACKAGE,AUTHORITY,SIGNER,7,"fixture-release");
    private static Observed state(String base,long updated,boolean enabled){
        return new Observed(DEFAULT_PACKAGE,AUTHORITY,SIGNER,7,"fixture-release",10101,true,enabled,true,
            new Installation(base,updated));
    }
    private static final class Port implements ProviderReadGate.Port {
        private final Observed before,after;
        private int reads;
        Port(Observed before,Observed after){this.before=before;this.after=after;}
        public Observed observe(){return reads==0?before:after;}
        public DisplayRow readDisplay(){reads++;return null;}
    }
    private static void refuse(Port port,ProviderReadGate.Rejection expected,int reads){
        try{ProviderReadGate.readRow(PIN,port);}
        catch(ProviderReadGate.Rejected e){
            if(e.reason==expected&&port.reads==reads)return;
            throw new AssertionError("Unexpected refusal status or read count");
        }
        throw new AssertionError("Unstable fixture installation was not rejected");
    }
    public static void main(String[] args){
        var before=state("/fixture/a/base.apk",1,true);
        var stable=new Port(before,state("/fixture/a/base.apk",1,true));
        ProviderReadGate.readRow(PIN,stable);
        if(stable.reads!=1)throw new AssertionError("Stable fixture control");
        refuse(new Port(before,state("/fixture/b/base.apk",1,true)),ProviderReadGate.Rejection.IDENTITY_CHANGED,1);
        refuse(new Port(before,state("/fixture/a/base.apk",2,true)),ProviderReadGate.Rejection.IDENTITY_CHANGED,1);
        var disabled=state("/fixture/a/base.apk",1,false);
        refuse(new Port(disabled,disabled),ProviderReadGate.Rejection.IDENTITY_REJECTED,0);
        System.out.println("PASS 4 installation continuity cases; metadata-equal replacement is rejected");
    }
}
