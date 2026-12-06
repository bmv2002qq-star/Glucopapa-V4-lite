package org.glukopapa.v4.lite.g0.m02;
import android.content.Context;
import java.math.BigDecimal;
import org.glukopapa.v4.lite.plate.ManualCatalog;
import org.glukopapa.v4.lite.plate.PortionLedger;
final class CatalogStoreProof{
    static final String ID="synthetic-catalog-a";
    static void check(boolean b,String label){if(!b)throw new IllegalStateException(label);}
    static void reject(Runnable r){boolean fail=false;try{r.run();}catch(RuntimeException e){fail=true;}check(fail,"Expected rejection");}
    static ManualCatalog.ManualEntry draft(String label,String carbs){return new ManualCatalog.ManualEntry(label,"Синтетический источник",PortionLedger.Unit.G,carbs,null,null,null);}
    static String run(Context c,String mode){
        if(mode.equals("cleanup")){c.deleteDatabase(CatalogStore.DB);check(!c.getDatabasePath(CatalogStore.DB).exists(),"Cleanup");return "clean";}
        if(mode.equals("seed")){
            c.deleteDatabase(CatalogStore.DB);
            try(var db=new CatalogStore(c)){
                check(db.visible().isEmpty(),"No built-in products");
                var h=db.create(ID,draft("A","1,25"));
                check(h.entry().version()==1&&h.generation()==1&&h.entry().per100().proteinG()==null,"Create null");
                reject(()->db.create(ID,draft("duplicate","1")));
                reject(()->db.create("not-synthetic",draft("bad","1")));
                reject(()->db.edit(ID,1,draft("fault","2"),true));
                check(db.head(ID).generation()==1&&db.exact(ID,2)==null,"Rollback");
                h=db.edit(ID,1,draft("B","2"),false);
                check(h.entry().version()==2&&h.generation()==2,"Edit");
                reject(()->db.edit(ID,1,draft("stale","3"),false));
                h=db.visibility(ID,2,true);
                check(h.hidden()&&h.generation()==3&&db.visible().isEmpty(),"Hide");
                reject(()->db.edit(ID,3,draft("hidden","3"),false));
                reject(()->db.visibility(ID,2,false));
                h=db.visibility(ID,3,false);
                check(!h.hidden()&&h.generation()==4&&db.visible().size()==1,"Show");
                reject(()->db.getWritableDatabase().execSQL("UPDATE versions SET label='bad' WHERE id=?",new Object[]{ID}));
                reject(()->db.getWritableDatabase().execSQL("DELETE FROM versions WHERE id=? AND version=1",new Object[]{ID}));
            }
            return "immutable catalog versions; CAS; rollback; hide/show";
        }
        if(!mode.equals("verify"))throw new IllegalArgumentException("Mode");
        try(var db=new CatalogStore(c)){
            var h=db.head(ID);var original=db.exact(ID,1);
            check(h.generation()==4&&!h.hidden()&&h.entry().version()==2&&"B".equals(h.entry().label())&&h.entry().per100().carbsG().compareTo(new BigDecimal("2"))==0,"Current after restart");
            check(original.version()==1&&"A".equals(original.label())&&original.per100().carbsG().compareTo(new BigDecimal("1.25"))==0&&original.per100().proteinG()==null,"Historical after restart");
            check(db.visible().size()==1&&db.exact(ID,3)==null,"No duplicate version");
            return "restart retains exact old and current versions";
        }
    }
}
