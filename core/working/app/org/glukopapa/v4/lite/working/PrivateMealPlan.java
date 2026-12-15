package org.glukopapa.v4.lite.working;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.glukopapa.v4.lite.plate.PortionLedger.Unit;
import org.glukopapa.v4.lite.plate.WholePortionPlan;
import org.glukopapa.v4.lite.plate.PortablePlan;
import org.glukopapa.v4.lite.plate.PlanTransfer;

/** Private planning-only store. No transaction or type can write to CORE fact storage. */
final class PrivateMealPlan extends SQLiteOpenHelper {
    static final String DB="private-food-plan.db";
    static final int LIMIT=100;
    private final String profile;
    record CatalogRef(String id,long revision,String source,boolean archived) {
        CatalogRef(String id,long revision,String source){this(id,revision,source,false);}
        CatalogRef {
            if(id==null || !id.matches("[A-Za-z0-9_-]{1,100}") || revision<1 || revision>9_007_199_254_740_991L ||
                    source==null || source.isBlank() || source.length()>230 || source.codePoints().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("Invalid catalog reference");
        }
    }
    record Direct(BigDecimal carbs,BigDecimal protein,BigDecimal fat,BigDecimal kcal){
        Direct{ new org.glukopapa.v4.lite.plate.WholePortionPlan.WholePortion(0,"Порция",carbs,protein,fat,kcal); }
    }
    record Row(String label, Unit unit, BigDecimal quantity,CatalogRef catalog,Direct direct) {
        Row(String label,Unit unit,BigDecimal quantity,CatalogRef catalog){this(label,unit,quantity,catalog,null);}
        static Row whole(String label,Direct value){return new Row(label,null,null,null,java.util.Objects.requireNonNull(value));}
        String caption(){return direct==null?label+" · "+quantity.toPlainString()+(unit==Unit.G?" г":" мл")+originCaption():label+" · БЖУ всей порции";}
        Row(String label,Unit unit,BigDecimal quantity){this(label,unit,quantity,null);}
        String originCaption(){
            return catalog==null?"":" · "+(catalog.archived()?"из копии, без связи с каталогом · ":"")
                +catalog.source()+" · версия "+catalog.revision();
        }
        Row {
            if(label==null || label.isBlank() || label.length()>120 ||
                label.codePoints().anyMatch(cp->Character.isISOControl(cp) || Character.getType(cp)==Character.FORMAT) ||
                (direct==null&&(unit==null||quantity==null||quantity.signum()<=0||quantity.scale()>3||quantity.compareTo(new BigDecimal("1000000"))>0))
                || (direct!=null&&(unit!=null||quantity!=null||catalog!=null)))
                throw new IllegalArgumentException("Invalid intended portion");
            label=label.strip();
        }
    }
    record Snapshot(long revision,List<Row> rows) {
        Snapshot { rows=List.copyOf(rows); }
    }
    PrivateMealPlan(Context c,String owner) {
        super(c.getApplicationContext(),DB,null,4);
        if(owner==null || !owner.matches("[A-Za-z0-9_-]{1,100}")) throw new IllegalArgumentException("Invalid profile");
        profile=owner;
    }
    @Override public void onConfigure(SQLiteDatabase db) { db.setForeignKeyConstraintsEnabled(true); }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE plan_head(profile TEXT PRIMARY KEY, revision INTEGER NOT NULL CHECK(revision BETWEEN 1 AND 9007199254740991)) WITHOUT ROWID");
        db.execSQL("CREATE TABLE intended(profile TEXT NOT NULL, ord INTEGER NOT NULL CHECK(ord BETWEEN 0 AND 99), label TEXT NOT NULL, unit TEXT NOT NULL CHECK(unit IN ('G','ML')), qty TEXT NOT NULL, PRIMARY KEY(profile,ord), FOREIGN KEY(profile) REFERENCES plan_head(profile)) WITHOUT ROWID");
        addCatalogColumns(db);addOriginKind(db);directTable(db);
    }
    private static void addCatalogColumns(SQLiteDatabase db){
        db.execSQL("ALTER TABLE intended ADD COLUMN catalog_id TEXT");
        db.execSQL("ALTER TABLE intended ADD COLUMN catalog_rev INTEGER");
        db.execSQL("ALTER TABLE intended ADD COLUMN catalog_source TEXT");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int before,int after) {
        if(after!=4||before<1||before>3)throw new IllegalStateException("Unsupported plan schema migration");
        if(before==1)addCatalogColumns(db);
        if(before<=2)addOriginKind(db);
        directTable(db);
    }
    private static void addOriginKind(SQLiteDatabase db){
        db.execSQL("ALTER TABLE intended ADD COLUMN archived INTEGER NOT NULL DEFAULT 0 CHECK(archived IN (0,1))");
    }
    private static void directTable(SQLiteDatabase db){
        db.execSQL("CREATE TABLE whole_portion(profile TEXT NOT NULL, ord INTEGER NOT NULL CHECK(ord BETWEEN 0 AND 99), label TEXT NOT NULL, c TEXT,p TEXT,f TEXT,e TEXT, PRIMARY KEY(profile,ord), FOREIGN KEY(profile) REFERENCES plan_head(profile), CHECK(c IS NOT NULL OR p IS NOT NULL OR f IS NOT NULL OR e IS NOT NULL)) WITHOUT ROWID");
    }
    private static BigDecimal num(android.database.Cursor c,int i){return c.isNull(i)?null:new BigDecimal(c.getString(i));}
    private static void put(ContentValues a,String k,BigDecimal v){if(v!=null)a.put(k,v.toPlainString());}
    private long revision(SQLiteDatabase db) {
        try(var c=db.rawQuery("SELECT revision FROM plan_head WHERE profile=?",new String[]{profile})) {
            return c.moveToFirst()?c.getLong(0):0;
        }
    }
    Snapshot load() {
        var db=getWritableDatabase();db.beginTransactionNonExclusive();
        try {
            var rows=new java.util.TreeMap<Integer,Row>();
            try(var cursor=db.rawQuery("SELECT label,unit,qty,catalog_id,catalog_rev,catalog_source,archived,ord FROM intended WHERE profile=? ORDER BY ord",new String[]{profile})) {
            while(cursor.moveToNext()){
                boolean none=cursor.isNull(3)&&cursor.isNull(4)&&cursor.isNull(5);
                if(!none && (cursor.isNull(3)||cursor.isNull(4)||cursor.isNull(5)))
                    throw new IllegalStateException("Incomplete catalog reference");
                if(none && cursor.getInt(6)!=0)throw new IllegalStateException("Origin kind without source");
                var ref=none?null:new CatalogRef(cursor.getString(3),cursor.getLong(4),cursor.getString(5),cursor.getInt(6)==1);
                rows.put(cursor.getInt(7),new Row(cursor.getString(0),Unit.valueOf(cursor.getString(1)),new BigDecimal(cursor.getString(2)),ref));
            }
            }
            try(var c=db.rawQuery("SELECT ord,label,c,p,f,e FROM whole_portion WHERE profile=? ORDER BY ord",new String[]{profile})){
                while(c.moveToNext())if(rows.put(c.getInt(0),Row.whole(c.getString(1),new Direct(num(c,2),num(c,3),num(c,4),num(c,5))))!=null)
                    throw new IllegalStateException("Overlapping draft rows");
            }
            if(rows.size()>LIMIT||!rows.isEmpty()&&(rows.firstKey()!=0||rows.lastKey()!=rows.size()-1))
                throw new IllegalStateException("Non-contiguous draft rows");
            return new Snapshot(revision(db),new ArrayList<>(rows.values()));
        } finally { db.endTransaction(); }
    }
    WholePortionPlan.Snapshot exportMixedPlan(){
        var plan=load();
        var legacy=new ArrayList<PlanTransfer.Row>();
        var origins=new ArrayList<PortablePlan.ArchivedOrigin>();
        var direct=new ArrayList<WholePortionPlan.WholePortion>();
        for(int slot=0;slot<plan.rows().size();slot++){
            var row=plan.rows().get(slot);
            if(row.direct()!=null){
                var d=row.direct();
                direct.add(new WholePortionPlan.WholePortion(slot,row.label(),d.carbs(),d.protein(),d.fat(),d.kcal()));
            }else{
                var ref=row.catalog();
                if(ref!=null)origins.add(new PortablePlan.ArchivedOrigin(legacy.size(),ref.id(),ref.revision(),ref.source()));
                legacy.add(new PlanTransfer.Row(row.label(),row.unit(),row.quantity()));
            }
        }
        return new WholePortionPlan.Snapshot(new PortablePlan.Snapshot(new PlanTransfer.Snapshot(plan.revision(),legacy),origins),direct);
    }
    static final Object FACT_CONTEXT_FENCE=new Object();

    void importMixedPlan(WholePortionPlan.Snapshot candidate){
        synchronized(FACT_CONTEXT_FENCE){importMixedPlanLocked(candidate);}
    }
    private void importMixedPlanLocked(WholePortionPlan.Snapshot candidate){
        var legacy=java.util.Objects.requireNonNull(candidate).legacy();
        if(legacy.plan().absent())throw new IllegalArgumentException("Missing saved plan");
        var extras=new java.util.HashMap<Integer,WholePortionPlan.WholePortion>();
        for(var p:candidate.portions())extras.put(p.slot(),p);
        var references=new java.util.HashMap<Integer,PortablePlan.ArchivedOrigin>();
        for(var ref:legacy.archivedOrigins())references.put(ref.row(),ref);
        var rows=new ArrayList<Row>();int ordinary=0;
        int count=legacy.plan().rows().size()+candidate.portions().size();
        for(int slot=0;slot<count;slot++){
            var direct=extras.get(slot);
            if(direct!=null){
                rows.add(Row.whole(direct.label(),new Direct(direct.carbs(),direct.protein(),direct.fat(),direct.kcal())));
            }else{
                var item=legacy.plan().rows().get(ordinary);
                var ref=references.get(ordinary++);
                rows.add(new Row(item.label(),item.unit(),item.quantity(),
                    ref==null?null:new CatalogRef(ref.originalId(),ref.originalRevision(),ref.declaredSource(),true)));
            }
        }
        var db=getWritableDatabase();db.beginTransaction();
        try{
            if(revision(db)!=0)throw new IllegalStateException("Target draft already exists");
            try(var c=db.rawQuery("SELECT EXISTS(SELECT 1 FROM intended WHERE profile=?) OR EXISTS(SELECT 1 FROM whole_portion WHERE profile=?)",new String[]{profile,profile})){
                if(!c.moveToFirst()||c.getInt(0)!=0)throw new IllegalStateException("Target draft is not empty");
            }
            var head=new ContentValues();head.put("profile",profile);head.put("revision",legacy.plan().revision());
            db.insertOrThrow("plan_head",null,head);
            writeRows(db,rows);db.setTransactionSuccessful();
        } finally {db.endTransaction();}
    }


    org.glukopapa.v4.lite.plate.PlanTransfer.Snapshot exportPlan() {
        var plan=load();
        if(plan.rows().stream().anyMatch(row->row.direct()!=null))throw new IllegalStateException("Direct rows require mixed backup");
        var rows=new ArrayList<org.glukopapa.v4.lite.plate.PlanTransfer.Row>();
        for(var row:plan.rows())rows.add(new org.glukopapa.v4.lite.plate.PlanTransfer.Row(row.label(),row.unit(),row.quantity()));
        return new org.glukopapa.v4.lite.plate.PlanTransfer.Snapshot(plan.revision(),rows);
    }

    org.glukopapa.v4.lite.plate.PortablePlan.Snapshot exportPortablePlan() {
        var plan=load();
        if(plan.rows().stream().anyMatch(row->row.direct()!=null))throw new IllegalStateException("Direct rows require mixed backup");
        var rows=new ArrayList<org.glukopapa.v4.lite.plate.PlanTransfer.Row>();
        var origins=new ArrayList<org.glukopapa.v4.lite.plate.PortablePlan.ArchivedOrigin>();
        for(var row:plan.rows()){
            if(row.catalog()!=null)origins.add(new org.glukopapa.v4.lite.plate.PortablePlan.ArchivedOrigin(
                rows.size(),row.catalog().id(),row.catalog().revision(),row.catalog().source()));
            rows.add(new org.glukopapa.v4.lite.plate.PlanTransfer.Row(row.label(),row.unit(),row.quantity()));
        }
        return new org.glukopapa.v4.lite.plate.PortablePlan.Snapshot(
            new org.glukopapa.v4.lite.plate.PlanTransfer.Snapshot(plan.revision(),rows),origins);
    }

    void importPortablePlan(org.glukopapa.v4.lite.plate.PortablePlan.Snapshot candidate) {
        synchronized(FACT_CONTEXT_FENCE){importPortablePlanLocked(candidate);}
    }
    private void importPortablePlanLocked(org.glukopapa.v4.lite.plate.PortablePlan.Snapshot candidate) {
        if(candidate==null||candidate.plan().absent())throw new IllegalArgumentException("Missing saved plan");
        var db=getWritableDatabase();db.beginTransaction();
        try {
            if(revision(db)!=0)throw new IllegalStateException("A plan already exists; nothing replaced");
            try(var c=db.rawQuery("SELECT EXISTS(SELECT 1 FROM intended WHERE profile=?)",new String[]{profile})){
                if(!c.moveToFirst()||c.getInt(0)!=0)throw new IllegalStateException("Target plan is not empty");
            }
            var h=new ContentValues();h.put("profile",profile);h.put("revision",candidate.plan().revision());
            db.insertOrThrow("plan_head",null,h);
            var origins=new java.util.HashMap<Integer,org.glukopapa.v4.lite.plate.PortablePlan.ArchivedOrigin>();
            for(var origin:candidate.archivedOrigins())origins.put(origin.row(),origin);
            int i=0;
            for(var row:candidate.plan().rows()){
                var n=new ContentValues();n.put("profile",profile);n.put("ord",i);n.put("label",row.label());
                n.put("unit",row.unit().name());n.put("qty",row.quantity().toPlainString());
                var origin=origins.get(i++);
                if(origin!=null){
                    n.put("catalog_id",origin.originalId());n.put("catalog_rev",origin.originalRevision());
                    n.put("catalog_source",origin.declaredSource());n.put("archived",1);
                }
                db.insertOrThrow("intended",null,n);
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }

    Snapshot store(long expected,List<Row> rows) {
        synchronized(FACT_CONTEXT_FENCE){return storeLocked(expected,rows);}
    }
    private Snapshot storeLocked(long expected,List<Row> rows) {
        var stable=List.copyOf(rows);
        if(stable.size()>LIMIT) throw new IllegalArgumentException("Plan capacity");
        var db=getWritableDatabase();db.beginTransaction();
        try {
            long current=revision(db);
            if(current!=expected || current>=9_007_199_254_740_991L) throw new IllegalStateException("Stale plan");
            var h=new ContentValues();h.put("revision",current+1);
            if(current==0) { h.put("profile",profile);db.insertOrThrow("plan_head",null,h); }
            else if(db.update("plan_head",h,"profile=? AND revision=?",new String[]{profile,Long.toString(current)})!=1)
                throw new IllegalStateException("Stale plan");
            db.delete("intended","profile=?",new String[]{profile});
            db.delete("whole_portion","profile=?",new String[]{profile});
            writeRows(db,stable);
            db.setTransactionSuccessful();return new Snapshot(current+1,stable);
        } finally { db.endTransaction(); }
    }
    private void writeRows(SQLiteDatabase db,List<Row> stable){
        int ord=0;
        for(Row item:stable) {
            var a=new ContentValues();a.put("profile",profile);a.put("ord",ord++);a.put("label",item.label());
            if(item.direct()!=null){
                var v=item.direct();put(a,"c",v.carbs());put(a,"p",v.protein());put(a,"f",v.fat());put(a,"e",v.kcal());
                db.insertOrThrow("whole_portion",null,a);continue;
            }
            a.put("unit",item.unit().name());a.put("qty",item.quantity().toPlainString());
            if(item.catalog()!=null){
                a.put("catalog_id",item.catalog().id());a.put("catalog_rev",item.catalog().revision());
                a.put("catalog_source",item.catalog().source());
                a.put("archived",item.catalog().archived()?1:0);
            }
            db.insertOrThrow("intended",null,a);
        }
    }
}
