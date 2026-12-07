package org.glukopapa.v4.lite.working;

import android.database.sqlite.SQLiteDatabase;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Read-only preparation and schema migration candidate. Not wired into CoreFactLedger. */
final class WorkingCorrectionMigration {
    static final String ASSET="v4-correction-migrate-v1-v2.sql";
    private WorkingCorrectionMigration(){}

    static void apply(SQLiteDatabase db,InputStream schema) throws IOException {
        if(!db.inTransaction() || db.getVersion()!=1)
            throw new IllegalStateException("Expected the V1 upgrade transaction");
        byte[] bytes=schema.readNBytes(32_769);
        if(bytes.length==0 || bytes.length>32_768)throw new IOException("Correction schema size");
        checkForeignKeys(db);
        String layout=new String(bytes,StandardCharsets.UTF_8);
        for(String ddl:layout.split("(?m)^-- @statement$")){
            if(!ddl.isBlank())db.execSQL(ddl.trim());
        }
        checkForeignKeys(db);
    }

    private static void checkForeignKeys(SQLiteDatabase db) throws IOException {
        try(var cursor=db.rawQuery("PRAGMA foreign_key_check",null)){
            if(cursor.moveToFirst())throw new IOException("Broken reference");
        }
    }
}
