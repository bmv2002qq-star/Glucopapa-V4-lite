package org.glukopapa.v4.lite.g0.core;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.IOException;
import java.util.*;
import org.glukopapa.v4.lite.wire.FactWire;

/** Private TEST-only restore transaction. No import, UI or external caller. */
final class FixtureRestore {
    private static final long MAX=9007199254740991L;
    private static final List<String> TABLES=List.of("fact","meal","meal_line","injection","receipt",
        "cgm_reading","correction_history","correction_receipt","settings_history");
    record Stamp(long revision,long epoch){}
    enum Fault{NONE,AFTER_DELETE,AFTER_COPY,AFTER_STATE}
    private record Trigger(String name,String sql){}
    private static List<Trigger> triggers(SQLiteDatabase db){
        var rows=new ArrayList<Trigger>();
        try(var c=db.rawQuery("SELECT name,sql FROM sqlite_master WHERE type='trigger' ORDER BY name",null)){
            while(c.moveToNext()){
                String name=c.getString(0),sql=c.getString(1);
                if(!name.matches("[A-Za-z0-9_]+")||sql==null)throw new IllegalStateException("Restore trigger schema");
                rows.add(new Trigger(name,sql));
            }
        }return List.copyOf(rows);
    }
    private static Object value(Cursor c,int i){
        return switch(c.getType(i)){
            case Cursor.FIELD_TYPE_NULL->null;
            case Cursor.FIELD_TYPE_INTEGER->c.getLong(i);
            case Cursor.FIELD_TYPE_STRING->c.getString(i);
            case Cursor.FIELD_TYPE_BLOB->c.getBlob(i);
            default->throw new IllegalStateException("Unexpected fixture storage type");
        };
    }
    private static Map<String,List<Object[]>> readRows(SQLiteDatabase db,long oldEpoch,long nextEpoch){
        Map<String,List<Object[]>> out=new LinkedHashMap<>();
        for(String table:TABLES){
            var list=new ArrayList<Object[]>();
            try(var c=db.rawQuery("SELECT * FROM "+table,null)){
                int ep=c.getColumnIndex("epoch"),packet=c.getColumnIndex("payload");
                while(c.moveToNext()){
                    if(list.size()>=10000)throw new IllegalStateException("Restore table limit");
                    Object[] row=new Object[c.getColumnCount()];
                    for(int i=0;i<row.length;i++)row[i]=value(c,i);
                    if(ep>=0&&!table.equals("receipt")&&!table.equals("correction_receipt")){
                        if(!(row[ep] instanceof Long n)||n!=oldEpoch)throw new IllegalStateException("Historical epoch requires explicit migration");
                        row[ep]=nextEpoch;
                        if(table.equals("correction_history")){
                            if(!(FactWire.decodeRequest((byte[])row[packet]) instanceof FactWire.Submit s)||s.epoch()!=oldEpoch)
                                throw new IllegalStateException("Restore history envelope");
                            row[packet]=FactWire.encodeRequest(new FactWire.Submit(s.requestId(),s.profile(),nextEpoch,s.occurred(),s.confirmed(),s.payload()));
                        }
                    }
                    // Receipts retain original epoch and digest, never become current-generation authorization.
                    list.add(row);
                }
            }out.put(table,list);
        }return out;
    }
    private static void check(SQLiteDatabase db,long epoch,long rev){
        try(var c=db.rawQuery("PRAGMA integrity_check",null)){
            if(!c.moveToFirst()||!"ok".equals(c.getString(0))||c.moveToNext())throw new IllegalStateException("Restore integrity");
        }
        try(var c=db.rawQuery("PRAGMA foreign_key_check",null)){
            if(c.moveToFirst())throw new IllegalStateException("Restore foreign keys");
        }
        for(String p:List.of("synthetic-p1","synthetic-p2")){
            if(CorrectionFixtureStore.readCurrent(db,p,epoch).revision()!=rev||SettingsFixtureStore.read(db,p,epoch).revision()!=rev)
                throw new IllegalStateException("Restore projection");
        }
    }
    /** Confirmation must identify the exact previously inspected private package. */
    static Stamp restore(TypedFixtureStore store,FixtureBackup backup,FixtureBackup.Stamp expectedBackup,long expectedRevision,long expectedEpoch,Fault fault)throws IOException{
        Objects.requireNonNull(fault);Objects.requireNonNull(expectedBackup);
        synchronized(RegistryState.class){
            try(var candidate=backup.stageVerified(store);
                var source=SQLiteDatabase.openDatabase(candidate.raw().toString(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS)){
                if(!candidate.stamp().equals(expectedBackup))throw new IllegalStateException("Restore backup changed");
                var db=store.getWritableDatabase();db.beginTransaction();
                try{
                    long[] live=TypedFixtureStore.state(db);
                    if(live[0]!=expectedRevision||live[1]!=expectedEpoch)throw new IllegalStateException("Restore stale confirmation");
                    long r=Math.max(live[0],candidate.stamp().revision()),e=Math.max(live[1],candidate.stamp().epoch());
                    if(r>=MAX||e>=MAX)throw new IllegalStateException("Restore stamp exhausted");
                    long revision=r+1,epoch=e+1;
                    var data=readRows(source,candidate.stamp().epoch(),epoch);
                    // Preserve identities from the live DB even when their facts are absent from the candidate.
                    RestoreRequestGuard.remember(db,db);
                    RestoreRequestGuard.remember(db,source);
                    var schema=triggers(db);
                    // Transactional DDL only on private fixture; original triggers restored before commit.
                    for(var trigger:schema)db.execSQL("DROP TRIGGER "+trigger.name());
                    for(int i=TABLES.size()-1;i>=0;i--)db.execSQL("DELETE FROM "+TABLES.get(i));
                    if(fault==Fault.AFTER_DELETE)throw new IllegalStateException("Injected restore delete");
                    for(var table:TABLES)for(var row:data.get(table)){
                        String placeholders=String.join(",",Collections.nCopies(row.length,"?"));
                        db.execSQL("INSERT INTO "+table+" VALUES("+placeholders+")",row);
                    }
                    if(fault==Fault.AFTER_COPY)throw new IllegalStateException("Injected restore copy");
                    db.execSQL("UPDATE state SET revision=?,epoch=? WHERE id=1",new Object[]{revision,epoch});
                    for(var trigger:schema)db.execSQL(trigger.sql());
                    if(fault==Fault.AFTER_STATE)throw new IllegalStateException("Injected restore state");
                    check(db,epoch,revision);
                    if(!triggers(db).equals(schema))throw new IllegalStateException("Restore triggers changed");
                    db.setTransactionSuccessful();return new Stamp(revision,epoch);
                }finally{db.endTransaction();}
            }
        }
    }
}
