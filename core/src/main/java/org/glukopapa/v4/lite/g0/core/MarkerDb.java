package org.glukopapa.v4.lite.g0.core;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.UUID;

final class MarkerDb extends SQLiteOpenHelper {
    MarkerDb(Context context) { super(context, "g0_marker.db", null, 1); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE marker (id INTEGER PRIMARY KEY CHECK(id=1), value TEXT NOT NULL)");
        db.execSQL("INSERT INTO marker(id,value) VALUES(1,?)", new Object[]{UUID.randomUUID().toString()});
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("G0 has no migration");
    }
    String marker() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT value FROM marker WHERE id=1", null)) {
            if (!c.moveToFirst()) throw new IllegalStateException("Marker missing");
            return c.getString(0);
        }
    }
}
