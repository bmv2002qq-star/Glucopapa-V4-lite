package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import org.glukopapa.v4.lite.plate.ManualCatalog.ManualEntry;
import org.glukopapa.v4.lite.plate.PortionLedger.Unit;
import org.glukopapa.v4.lite.plate.PrivateManualCatalog;

public final class CatalogStoreInstrument extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args);start(); }
    private static void check(boolean pass,String step) { if(!pass) throw new AssertionError(step); }
    private static void stale(Runnable work) {
        try { work.run(); } catch(IllegalStateException e) { return; }
        throw new AssertionError("Stale input accepted");
    }
    @Override public void onStart() {
        var c=getTargetContext();var out=new Bundle();
        try {
            check(c.getPackageName().equals("org.glukopapa.v4.lite.core.ledgerprobe"),"isolated QA");
            c.deleteDatabase(PrivateManualCatalog.DATABASE);
            var entry=new ManualEntry("Example","Fixture label",Unit.G,"7,2","0","","");
            try(var catalog=new PrivateManualCatalog(c,"a");var b=new PrivateManualCatalog(c,"b")) {
                check(catalog.visible().isEmpty(),"fresh no data");
                catalog.create("item",entry);
                b.create("item",new ManualEntry("Another","Fixture only",Unit.ML,"",null,null,null));
                var item=catalog.exact("item",1).orElseThrow();
                check(item.product().per100().carbsG().toPlainString().equals("7.2") &&
                    item.product().per100().proteinG().signum()==0 && item.product().per100().fatG()==null,"decimal and unknown");
                catalog.edit("item",1,new ManualEntry("Edited","Other label",Unit.G,"9","0","",""));
                stale(()->catalog.edit("item",1,entry));
                stale(()->catalog.setHidden("item",1,true));
                catalog.setHidden("item",2,true);
                stale(()->catalog.edit("item",2,entry));
                check(catalog.visible().isEmpty() && b.visible().get(0).product().basis()==Unit.ML,"scoped hide");
                check(catalog.exact("item",1).orElseThrow().displayName().equals("Example") &&
                    b.exact("item",2).isEmpty(),"history and profile bounds");
                try {
                    catalog.getWritableDatabase().execSQL("DELETE FROM product_version");
                    throw new AssertionError("Versions could be removed");
                } catch(android.database.sqlite.SQLiteConstraintException expected) { /* no mutation */ }
            }
            try(var catalog=new PrivateManualCatalog(c,"a")) {
                check(catalog.visible().isEmpty(),"hide survives restart");
                catalog.setHidden("item",2,false);
                check(catalog.visible().size()==1 && catalog.visible().get(0).revision()==2,"show exact revision");
            }
            check(c.deleteDatabase(PrivateManualCatalog.DATABASE),"isolated cleanup");
            out.putString("result","PASS");out.putString("detail","empty catalog; manual provenance; missing vs zero; revision, hide and restart; scoped history");
            finish(Activity.RESULT_OK,out);
        } catch(Exception|AssertionError error) {
            c.deleteDatabase(PrivateManualCatalog.DATABASE);
            out.putString("result","FAIL");out.putString("reason",android.util.Log.getStackTraceString(error));finish(Activity.RESULT_CANCELED,out);
        }
    }
}
