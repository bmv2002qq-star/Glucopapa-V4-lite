package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.database.sqlite.SQLiteDatabase;
import android.os.Build;
import android.os.Bundle;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

public final class LedgerReceiptProjectionInstrument extends Instrumentation {
    private static final String QA = "org.glukopapa.v4.lite.core.ledgerprobe";
    private static final String DDL = "CREATE TABLE qa_restore_receipt(epoch INTEGER PRIMARY KEY, original TEXT NOT NULL)";
    private static final String MARK = "QA_RECEIPT_SENTINEL_NOT_PORTABLE_f53be11e";
    private record SchemaRow(String type,String name,String table,String sql) {}
    @Override public void onCreate(Bundle args) { super.onCreate(args);start(); }

    private static void check(boolean good,String phase) {
        if(!good) throw new AssertionError(phase);
    }

    private static List<SchemaRow> schema(SQLiteDatabase db) {
        var result=new ArrayList<SchemaRow>();
        try(var c=db.rawQuery("SELECT type,name,tbl_name,sql FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' AND name!='android_metadata' ORDER BY type,name",null)) {
            while(c.moveToNext()) result.add(new SchemaRow(c.getString(0),c.getString(1),c.getString(2),c.getString(3)));
        }
        return List.copyOf(result);
    }

    private static void vacuum(SQLiteDatabase db,Path file) { db.execSQL("VACUUM INTO ?",new Object[]{file.toString()}); }

    private static SQLiteDatabase open(Path file, int mode) {
        return SQLiteDatabase.openDatabase(file.toString(),null,mode|SQLiteDatabase.NO_LOCALIZED_COLLATORS);
    }

    private static byte[] pack(Path file,char[] phrase,boolean checkSentinel) throws IOException {
        byte[] raw=Files.readAllBytes(file);
        try {
            boolean contains = new String(raw,StandardCharsets.ISO_8859_1).contains(MARK);
            check(contains != checkSentinel,checkSentinel ? "Receipt leaked into projected bytes" : "Receipt control absent");
            return WorkingBackupEnvelope.pack(raw,phrase);
        } finally { Arrays.fill(raw,(byte)0); }
    }
    private static void readOnlyReject(WorkingLedgerBackup reader,byte[] archive,char[] phrase) throws IOException {
        try { reader.preview(archive,"a",phrase); }
        catch(IOException failure) {
            check("Unsupported journal schema".equals(failure.getMessage()),"Negative archive rejected for an unrelated reason");
            return;
        }
        throw new AssertionError("Unexpected acceptance of receipt-bearing archive");
    }

    private static void cleanup(Path dir) throws IOException {
        try(var files=Files.list(dir)) {
            for(Path path:files.toList()) Files.deleteIfExists(path);
        }
        Files.deleteIfExists(dir);
    }

    @Override public void onStart() {
        var context=getTargetContext();
        var out=new Bundle();
        if(!QA.equals(context.getPackageName()) || !"ranchu".equals(Build.HARDWARE) || Build.VERSION.SDK_INT!=36) {
            finish(Activity.RESULT_CANCELED,out);return;
        }
        Path dir=null;
        char[] phrase="Fixture archive phrase only".toCharArray();
        byte[] unprojected=null, projected=null;
        try {
            context.deleteDatabase(CoreFactLedger.DB);
            dir=Files.createTempDirectory(context.getCacheDir().toPath(),"v1-receipt-projection-");
            Path scratch=dir.resolve("private.sqlite"), portable=dir.resolve("portable.sqlite");
            CoreFactLedger.Receipt meal,shot;
            List<SchemaRow> canonical;
            try(var ledger=new CoreFactLedger(context)) {
                ledger.initializeProfile("a");
                var db=ledger.getWritableDatabase();
                canonical=schema(db);
                check(db.getVersion()==1,"Known V1 oracle");
                var writer=new ConfirmedFactWriter(ledger);
                var time=Instant.parse("2026-01-01T12:00:00Z");
                var line=new FactCodec.MealLine("item","fixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                        new FactCodec.Nutrients(null,null,null,null));
                meal=writer.confirmMeal(new ConfirmedFactWriter.VerifiedScope("a",0,ConfirmedFactWriter.Role.M02),
                        "meal-fixture",time,time,new FactCodec.Meal(List.of(line),null));
                shot=writer.confirmInjection(new ConfirmedFactWriter.VerifiedScope("a",0,ConfirmedFactWriter.Role.M03),
                        "shot-fixture",time,time,new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,meal.factId()));
                db.execSQL(DDL);
                db.execSQL("INSERT INTO qa_restore_receipt VALUES(1,?)",new Object[]{MARK});
                synchronized(WorkingBackupStage.LOCK) {
                    vacuum(db,scratch);
                    unprojected=pack(scratch,phrase,false);
                    try(var copy=open(scratch,SQLiteDatabase.OPEN_READWRITE)) {
                        var rows=new ArrayList<>(schema(copy));
                        check(rows.remove(new SchemaRow("table","qa_restore_receipt","qa_restore_receipt",DDL))
                                && rows.equals(canonical),"Only exact QA object may be removed");
                        copy.execSQL("DROP TABLE qa_restore_receipt");
                        check(schema(copy).equals(canonical),"Scratch remainder matches clean V1");
                        vacuum(copy,portable);
                    }
                }
                try(var p=open(portable,SQLiteDatabase.OPEN_READONLY)) {
                    check(p.getVersion()==1 && schema(p).equals(canonical),"Exact portable V1 schema, generated index and triggers");
                }
                projected=pack(portable,phrase,true);
                try(var rows=db.rawQuery("SELECT original FROM qa_restore_receipt",null)) {
                    check(rows.moveToFirst() && MARK.equals(rows.getString(0)) && !rows.moveToNext(),"Live receipt unchanged");
                }
            }
            check(context.deleteDatabase(CoreFactLedger.DB),"Reset only the QA reader");
            try(var clean=new CoreFactLedger(context)) {
                clean.initializeProfile("a");
                check(schema(clean.getReadableDatabase()).equals(canonical),"Clean V1 reader");
                var reader=new WorkingLedgerBackup(context,clean);
                readOnlyReject(reader,unprojected,phrase);
                try(var material=reader.material(projected,"a",phrase)) {
                    var facts=material.facts();
                    check(material.preview().revision()==2 && facts.size()==2
                            && facts.get(0).id().equals(meal.factId()) && facts.get(0).digest().equals(meal.digest())
                            && facts.get(1).id().equals(shot.factId()) && facts.get(1).digest().equals(shot.digest())
                            && facts.get(1).linked().equals(meal.factId()),"Exact linked rows and retained fact receipts");
                }
                check(clean.head("a").revision()==0,"Reader did not mutate journal");
            }
            cleanup(dir);dir=null;
            out.putString("result","PASS");
            out.putString("detail","Exact V1 archive accepted; receipt bytes removed, linked facts/digests intact, receipt-bearing archive refused");
        } catch(Exception|AssertionError failure) {
            out.putString("phase",failure.getClass().getSimpleName()+": "+failure.getMessage());
        } finally {
            context.deleteDatabase(CoreFactLedger.DB);
            Arrays.fill(phrase,'\u0000');
            if(unprojected!=null) Arrays.fill(unprojected,(byte)0);
            if(projected!=null) Arrays.fill(projected,(byte)0);
            if(dir!=null) try { cleanup(dir); } catch(IOException ignored) {}
        }
        finish(out.containsKey("result") ? Activity.RESULT_OK : Activity.RESULT_CANCELED,out);
    }
}
