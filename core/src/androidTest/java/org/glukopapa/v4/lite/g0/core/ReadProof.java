package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

final class ReadProof {
    private static void check(boolean b,String s) { if(!b) throw new IllegalStateException(s); }
    private static void reject(Class<? extends RuntimeException> type,Runnable r) {
        try { r.run(); } catch(RuntimeException e) { if(type.isInstance(e)) return; throw e; }
        throw new IllegalStateException("Expected "+type.getSimpleName());
    }
    static String run(Context context) {
        context.deleteDatabase(G0Store.DB);
        try(G0Store store=new G0Store(context)) {
            var a=new G0Store.Scope("synthetic-p1","synthetic-a");
            var b=new G0Store.Scope("synthetic-p1","synthetic-b");
            var p=new G0Store.Scope("synthetic-p2","synthetic-a");
            var caller=new G0ReadGateway.Caller(1234,a,1,true);
            var other=new G0ReadGateway.Caller(1235,b,1,true);
            var otherProfile=new G0ReadGateway.Caller(1234,p,1,true);
            var revoked=new G0ReadGateway.Caller(1234,a,2,false);
            var replaced=new G0ReadGateway.Caller(1234,a,2,true);
            var ops=new ArrayList<G0Store.Op>();
            for(int i=0;i<500;i++) ops.add(new G0Store.Op("f"+i,0,"synthetic:a"));
            store.write(a,"batch",0,ops,G0Store.Fault.NONE);
            store.write(a,"tail",0,List.of(new G0Store.Op("tail",0,"synthetic:b")),G0Store.Fault.NONE);
            store.write(b,"b",0,List.of(new G0Store.Op("other",0,"synthetic:c")),G0Store.Fault.NONE);
            store.write(p,"p",0,List.of(new G0Store.Op("f0",0,"synthetic:d")),G0Store.Fault.NONE);
            AtomicLong now=new AtomicLong(100);
            var gateway=new G0ReadGateway(store,now::get,100,4);
            var first=gateway.first(caller,0,0,500);
            check(first.rows().size()==500 && !first.transferComplete() && first.nextCursor()!=null,"first page");
            check(first.rows().get(0).ordinal()==0 && first.rows().get(499).ordinal()==499,"order");
            reject(SecurityException.class,()->gateway.next(other,first.nextCursor()));
            reject(SecurityException.class,()->gateway.next(otherProfile,first.nextCursor()));
            reject(SecurityException.class,()->gateway.next(replaced,first.nextCursor()));
            reject(SecurityException.class,()->gateway.next(revoked,first.nextCursor()));
            reject(SecurityException.class,()->gateway.next(new G0ReadGateway.Caller(999,a,1,true),first.nextCursor()));
            var last=gateway.next(caller,first.nextCursor());
            check(last.rows().size()==1 && last.rows().get(0).id().equals("tail"),"last page");
            check(last.transferComplete() && last.nextCursor()==null && last.stamp().equals(first.stamp()) && last.afterRevision()==0,"complete");
            reject(G0Store.Unknown.class,()->gateway.next(caller,first.nextCursor()));
            check(gateway.first(other,0,0,500).rows().size()==1,"owner scope");
            check(gateway.first(otherProfile,0,0,500).rows().get(0).payload().equals("synthetic:d"),"profile scope");
            check(gateway.first(caller,4,0,500).rows().isEmpty(),"empty page");
            reject(IllegalArgumentException.class,()->gateway.first(caller,0,0,501));
            reject(SecurityException.class,()->gateway.first(revoked,0,0,1));
            var expired=gateway.first(caller,0,0,1);
            now.set(200);
            reject(G0Store.Unknown.class,()->gateway.next(caller,expired.nextCursor()));
            var stale=gateway.first(caller,0,0,1);
            store.write(a,"edit",0,List.of(new G0Store.Op("f0",1,"synthetic:new")),G0Store.Fault.NONE);
            reject(G0Store.Unknown.class,()->gateway.next(caller,stale.nextCursor()));
            var old=gateway.first(caller,0,0,1);
            reject(G0Store.Unknown.class,()->new G0ReadGateway(store,now::get,100,4).next(caller,old.nextCursor()));
            store.getWritableDatabase().execSQL("UPDATE state SET epoch=1");
            reject(G0Store.Unknown.class,()->gateway.next(caller,old.nextCursor()));
            reject(G0Store.Unknown.class,()->gateway.first(caller,0,0,1));
            return "read-proof";
        } finally { context.deleteDatabase(G0Store.DB); }
    }
}
