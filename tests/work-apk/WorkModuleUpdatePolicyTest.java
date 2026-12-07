package org.glukopapa.v4.lite.working;

import static org.glukopapa.v4.lite.working.WorkModuleUpdatePolicy.Decision.*;
import org.glukopapa.v4.lite.working.WorkModuleUpdatePolicy.Decision;
import org.glukopapa.v4.lite.working.WorkModuleUpdatePolicy.Identity;
import org.glukopapa.v4.lite.working.WorkModuleUpdatePolicy.Pins;

public final class WorkModuleUpdatePolicyTest {
    static final String A="a".repeat(64),B="b".repeat(64),C="c".repeat(64),P="org.glukopapa.v4.lite.";
    static final Pins PINS=new Pins(A,B,C);
    static Identity id(String pkg,String module,long version,int sdk,Integer low,Integer high,String pin,boolean form){
        return new Identity(P+pkg,module,version,sdk,low,high,pin,form);
    }
    static int passed;
    static void check(Decision expected,Identity incoming,Identity installed){
        var actual=WorkModuleUpdatePolicy.check(incoming,installed,PINS,36);
        if(actual!=expected)throw new AssertionError("expected="+expected+" got="+actual);
        passed++;
    }
    public static void main(String[] args){
        var valid=id("m01","m01",2,34,1,1,A,true);
        check(ACCEPT,valid,null);
        check(ACCEPT,valid,id("m01",null,1,34,null,null,A,true));
        check(VERSION,valid,valid);
        check(VERSION,valid,id("m01","m01",3,34,1,1,A,true));
        check(INSTALLED,valid,id("m01","m01",1,34,1,1,B,true));
        check(PACKAGE,id("core","m01",2,34,1,1,A,true),null);
        check(PACKAGE,id("m04","m04",2,34,1,1,A,true),null);
        check(MODULE,id("m01",null,2,34,1,1,A,true),null);
        check(MODULE,id("m01","m02",2,34,1,1,A,true),null);
        check(SIGNER,id("m02","m02",2,34,1,1,A,true),null);
        check(ACCEPT,id("m02","m02",2,34,1,1,B,true),null);
        check(ACCEPT,id("m03","m03",2,34,1,1,C,true),null);
        check(CONTRACT,id("m01","m01",2,34,null,1,A,true),null);
        check(CONTRACT,id("m01","m01",2,34,2,3,A,true),null);
        check(CONTRACT,id("m01","m01",2,34,1,0,A,true),null);
        check(ANDROID,id("m01","m01",2,37,1,1,A,true),null);
        check(FORM,id("m01","m01",2,34,1,1,A,false),null);
        check(FORM,null,null);
        System.out.println("PASS WORK update policy "+passed+"/18");
    }
}
