package org.glukopapa.v4.lite.g0.m01;
import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import java.util.ArrayList;
import org.glukopapa.v4.lite.journal.JournalProjection;
import org.glukopapa.v4.lite.journal.JournalProjection.*;

/** Debug-only adapter for the artificial G0 feed. No medical payload, no persistent cache. */
final class JournalIpcClient {
    static final Uri FIRST=Uri.parse("content://org.glukopapa.v4.lite.g0.core.synthetic/changes");
    static Uri next(String cursor) { return Uri.parse("content://org.glukopapa.v4.lite.g0.core.synthetic/next").buildUpon().appendPath(cursor).build(); }
    static Page read(ContentResolver resolver,String token) {
        try(Cursor c=resolver.query(token==null?FIRST:next(token),null,null,null,null)) {
            if(c==null) throw new IllegalStateException("Missing page");
            var e=c.getExtras();
            for(String key:new String[]{"profile","epoch","revision","afterRevision","transferComplete","nextCursor"})
                if(!e.containsKey(key)) throw new IllegalStateException("Missing page metadata");
            String profile=e.getString("profile");
            if(!"synthetic-p1".equals(profile)) throw new SecurityException("Unexpected synthetic scope");
            var stamp=new Stamp(profile,e.getLong("epoch"),e.getLong("revision"));
            var changes=new ArrayList<Change>();
            while(c.moveToNext()) {
                String payload=c.getString(4);
                if(payload==null || !payload.matches("synthetic:[A-Za-z0-9_-]{1,80}")) throw new IllegalStateException("Non-fixture payload");
                // Metadata-only placeholder kind for the test feed, not a real meal or injection.
                changes.add(new Change(c.getLong(0),c.getInt(1),new Fact(c.getString(2),profile,Kind.MEAL,State.CONFIRMED,c.getLong(3))));
            }
            return new Page(stamp,e.getLong("afterRevision"),changes,e.getString("nextCursor"),e.getBoolean("transferComplete"));
        }
    }
    static View load(ContentResolver resolver) {
        var projection=new JournalProjection(2000,20);
        Page page=read(resolver,null);
        // Seed proof only: known empty initial revision of the artificial fixture.
        projection.replace(new Stamp("synthetic-p1",0,0),java.util.List.of(),true,true);
        projection.begin(page.stamp());
        String token=null;
        for(int i=0;i<20;i++) {
            projection.append(token,page);
            if(page.transferComplete()) return projection.view();
            token=page.nextCursor();
            page=read(resolver,token);
        }
        throw new IllegalStateException("Incomplete chain");
    }
}
