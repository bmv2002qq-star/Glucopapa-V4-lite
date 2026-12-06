package org.glukopapa.v4.lite.g0.m01;
import android.database.MatrixCursor;
import android.os.Bundle;
import java.util.*;
final class JournalChangeClientNegativeProof{
    private static final String[] COLS={"revision","ordinal","id","owner","kind","version","state"};
    private static MatrixCursor page(long revision,int offset,boolean complete,String token,Object[][] rows,String fault){
        var c=new MatrixCursor(COLS);
        for(var row:rows)c.addRow(row);
        var b=new Bundle();b.putInt("schemaVersion",1);b.putString("scope","TEST");b.putString("profile","synthetic-p1");
        b.putLong("epoch",0);b.putLong("afterRevision",0);b.putLong("revision",revision);b.putString("asOfUtc","2026-01-01T00:00:00Z");
        b.putInt("pageSize",1);b.putInt("offset",offset);b.putBoolean("transferComplete",complete);b.putBoolean("refreshRequired",revision!=0);
        b.putString("realHistoryStatus","NOT_PROVEN");b.putString("nextCursor",token);
        switch(fault){
            case "profile"->b.putString("profile","synthetic-p2");
            case "scope"->b.putString("scope","WORK");
            case "epoch"->b.putLong("epoch",1);
            case "checkpoint"->b.putLong("afterRevision",1);
            case "extra"->b.putDouble("numericResult",7);
            case "time"->b.putString("asOfUtc","2026-01-01T00:01:00Z");
            case "refresh"->b.putBoolean("refreshRequired",false);
            case "offset"->b.putInt("offset",9);
            default->{}
        }
        c.setExtras(b);return c;
    }
    private static Object[] row(long rev,long version,String state){return new Object[]{rev,0,"synthetic-fact","M02","MEAL",version,state};}
    private static void denied(TypedJournalClient.PageReader reader){
        boolean rejected=false;try{JournalChangeClient.readPages(0,0,1,reader);}catch(RuntimeException e){rejected=true;}
        if(!rejected)throw new IllegalStateException("Malformed change page accepted");
    }
    static void run(){
        String token="1".repeat(64);
        for(String fault:List.of("profile","scope","epoch","checkpoint","extra","refresh","offset"))
            denied(u->page(1,0,true,null,new Object[][]{row(1,1,"CONFIRMED")},fault));
        denied(u->page(1,0,true,token,new Object[][]{row(1,1,"CONFIRMED")},""));
        denied(u->page(1,0,false,token,new Object[][]{},""));
        denied(u->page(2,0,true,null,new Object[][]{row(2,2,"CONFIRMED")},""));
        denied(u->page(1,0,true,null,new Object[][]{{1,0,"synthetic-fact","M03","MEAL",1,"CONFIRMED"}},""));
        denied(u->page(1,0,true,null,new Object[][]{{1,0,"synthetic-fact","M02","MEAL","1","CONFIRMED"}},""));
        for(String fault:List.of("time","revision","repeat","version","state","empty","replay")){
            var calls=new java.util.concurrent.atomic.AtomicInteger();
            denied(u->{
                if(calls.getAndIncrement()==0)return page(4,0,false,token,new Object[][]{row(1,1,"CONFIRMED")},"");
                return switch(fault){
                    case "time"->page(4,1,true,null,new Object[][]{row(2,2,"CONFIRMED")},"time");
                    case "revision"->page(5,1,true,null,new Object[][]{row(2,2,"CONFIRMED")},"");
                    case "repeat"->page(4,1,true,null,new Object[][]{row(1,2,"CONFIRMED")},"");
                    case "version"->page(4,1,true,null,new Object[][]{row(3,3,"CONFIRMED")},"");
                    case "state"->page(4,1,true,null,new Object[][]{row(2,2,"UNKNOWN")},"");
                    case "empty"->page(4,1,true,null,new Object[][]{},"");
                    default->page(4,1,false,token,new Object[][]{row(2,2,"CONFIRMED")},"");
                };
            });
        }
        var calls=new java.util.concurrent.atomic.AtomicInteger();
        denied(u->switch(calls.getAndIncrement()){
            case 0->page(3,0,false,token,new Object[][]{row(1,1,"CONFIRMED")},"");
            case 1->page(3,1,false,"2".repeat(64),new Object[][]{row(2,2,"VOIDED")},"");
            default->page(3,2,true,null,new Object[][]{row(3,3,"CONFIRMED")},"");
        });
    }
}
