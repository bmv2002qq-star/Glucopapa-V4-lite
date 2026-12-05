package org.glukopapa.v4.lite.g0.core;
import android.content.Context;
import android.database.Cursor;
import java.util.List;

final class StoreProof {
    private static final G0Store.Scope A=new G0Store.Scope("synthetic-p1","synthetic-a"),
        B=new G0Store.Scope("synthetic-p1","synthetic-b"), P=new G0Store.Scope("synthetic-p2","synthetic-a");
    private static List<G0Store.Op> one(String id,long v,String text) {
        return List.of(new G0Store.Op(id,v,"synthetic:"+text));
    }
    private static void check(boolean value,String label) {
        if(!value) throw new IllegalStateException(label);
    }
    private static void rejects(Class<? extends RuntimeException> type,Runnable body) {
        try { body.run(); } catch(RuntimeException e) { if(type.isInstance(e)) return; throw e; }
        throw new IllegalStateException("Expected "+type.getSimpleName());
    }
    private static long scalar(G0Store s,String sql) {
        try(Cursor c=s.getReadableDatabase().rawQuery(sql,null)) {
            if(!c.moveToFirst()) throw new IllegalStateException("No row");
            return c.getLong(0);
        }
    }
    static String run(Context c,String mode) {
        if("seed".equals(mode)) {
            c.deleteDatabase(G0Store.DB);
            try(G0Store s=new G0Store(c)) {
                for(G0Store.Fault f:List.of(G0Store.Fault.AFTER_FACT,G0Store.Fault.AFTER_RECEIPT)) {
                    rejects(G0Store.Injected.class,()->s.write(A,"r",0,one("f",0,"a"),f));
                    check(scalar(s,"SELECT count(*) FROM fact")==0,"fact rollback");
                    check(scalar(s,"SELECT count(*) FROM changes")==0,"changes rollback");
                    check(scalar(s,"SELECT count(*) FROM receipt")==0,"receipt rollback");
                    check(scalar(s,"SELECT revision FROM state")==0,"revision rollback");
                }
                var batch=List.of(new G0Store.Op("f",0,"synthetic:a"),new G0Store.Op("g",0,"synthetic:b"));
                var receipt=s.write(A,"r",0,batch,G0Store.Fault.NONE);
                check(receipt.revision()==1,"batch revision");
                check(scalar(s,"SELECT count(*) FROM changes WHERE revision=1")==2,"atomic batch");
                check(s.write(A,"r",0,batch,G0Store.Fault.NONE).equals(receipt),"retry");
                rejects(G0Store.Conflict.class,()->s.write(A,"r",0,one("f",1,"other"),G0Store.Fault.NONE));
                rejects(G0Store.Conflict.class,()->s.write(A,"r2",0,List.of(new G0Store.Op("new",0,"synthetic:c"),new G0Store.Op("f",0,"synthetic:d")),G0Store.Fault.NONE));
                check(scalar(s,"SELECT count(*) FROM fact")==2,"batch rollback");
                check(s.lookup(B,"r",0)==null && s.lookup(P,"r",0)==null,"receipt scope");
                rejects(SecurityException.class,()->s.write(B,"r",0,one("f",1,"other"),G0Store.Fault.NONE));
                check(s.write(P,"r",0,one("f",0,"other"),G0Store.Fault.NONE).revision()==2,"profile isolation");
                check(scalar(s,"SELECT count(*) FROM fact")==3,"profile records");
                return receipt.digest();
            }
        }
        if("verify".equals(mode)) {
            try(G0Store s=new G0Store(c)) {
                var receipt=s.lookup(A,"r",0);
                check(receipt!=null && receipt.revision()==1,"durable receipt");
                check(s.write(A,"r",0,List.of(new G0Store.Op("f",0,"synthetic:a"),new G0Store.Op("g",0,"synthetic:b")),G0Store.Fault.NONE).equals(receipt),"durable retry");
                check(scalar(s,"SELECT count(*) FROM fact")==3,"no duplicate fact");
                check(scalar(s,"SELECT count(*) FROM receipt")==2,"no duplicate receipt");
                check(scalar(s,"SELECT revision FROM state")==2,"no revision advance");
                s.getWritableDatabase().execSQL("UPDATE state SET epoch=1");
                rejects(G0Store.Unknown.class,()->s.lookup(A,"r",0));
                rejects(G0Store.Unknown.class,()->s.write(A,"r",0,one("f",1,"a"),G0Store.Fault.NONE));
                check(scalar(s,"SELECT count(*) FROM fact")==3,"old epoch unchanged");
                return receipt.digest();
            } finally { c.deleteDatabase(G0Store.DB); }
        }
        throw new IllegalArgumentException("Bad store mode");
    }
}
