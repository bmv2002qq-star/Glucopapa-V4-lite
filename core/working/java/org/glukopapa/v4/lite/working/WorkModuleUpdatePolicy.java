package org.glukopapa.v4.lite.working;

import java.util.Objects;

final class WorkModuleUpdatePolicy {
    static final String MODULE="org.glukopapa.v4.lite.work.module";
    static final String API_MIN="org.glukopapa.v4.lite.work.apiMin";
    static final String API_MAX="org.glukopapa.v4.lite.work.apiMax";
    static final int CORE_API=1;
    private static final String PREFIX="org.glukopapa.v4.lite.";

    enum Decision { ACCEPT, PACKAGE, MODULE, SIGNER, VERSION, CONTRACT, ANDROID, FORM, INSTALLED }
    record Identity(String pkg,String module,long version,int androidMin,Integer apiMin,Integer apiMax,
                    String signer,boolean singleBase) {}
    record Pins(String m01,String m02,String m03) {
        String forModule(String module) {
            return switch(module){ case "m01"->m01;case "m02"->m02;case "m03"->m03;default->null; };
        }
    }

    static String moduleFor(String pkg) {
        if(pkg==null)return "";
        return switch(pkg) {
            case PREFIX+"m01"->"m01";case PREFIX+"m02"->"m02";case PREFIX+"m03"->"m03";default->"";
        };
    }

    static Decision check(Identity apk,Identity installed,Pins pins,int android) {
        if(apk==null || !apk.singleBase())return Decision.FORM;
        String id=moduleFor(apk.pkg());
        if(id.isEmpty())return Decision.PACKAGE;
        if(!id.equals(apk.module()))return Decision.MODULE;
        String pin=pins.forModule(id);
        if(pin==null || !pin.matches("[0-9a-f]{64}") || !pin.equals(apk.signer()))return Decision.SIGNER;
        if(apk.version()<=0)return Decision.VERSION;
        if(apk.apiMin()==null || apk.apiMax()==null || apk.apiMin()<1 || apk.apiMin()>CORE_API || apk.apiMax()<CORE_API)
            return Decision.CONTRACT;
        if(apk.androidMin()<34 || apk.androidMin()>android)return Decision.ANDROID;
        if(installed!=null) {
            if(!Objects.equals(installed.pkg(),apk.pkg()) || !pin.equals(installed.signer())
                || !installed.singleBase() || installed.version()<=0)return Decision.INSTALLED;
            if(apk.version()<=installed.version())return Decision.VERSION;
        }
        return Decision.ACCEPT;
    }
}
