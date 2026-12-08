package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Arrays;
import java.time.Instant;
import java.util.List;
import org.glukopapa.v4.lite.contract.FactCodec;

/** Installed separately, same disposable signing key, never packaged into CORE. */
public final class FixtureLinkedWriter extends Instrumentation {
    private String fixture;
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        fixture=args==null?"":args.getString("fixture","");
        if(!List.of("GP4TRANSFER","GP4NUTRITION","GP4ARCHIVERANGE","GP4LEGACYV1","GP4BOUNDSAF","GP4BOUNDSAFVERIFY","GP4ROWCAPTION").contains(fixture)) {
            finish(Activity.RESULT_CANCELED,new Bundle());return;
        }
        start();
    }
    @Override public void onStart() {
        var c=getTargetContext();var out=new Bundle();
        try {
            if(Build.VERSION.SDK_INT!=36 || !"ranchu".equals(Build.HARDWARE)
                || !"org.glukopapa.v4.lite.core".equals(c.getPackageName()))throw new IllegalStateException("Disposable emulator only");
            var p="local-owner";
            var t=Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
            try(var ledger=new CoreFactLedger(c)) {
                var head=ledger.head(p);
                if(fixture.equals("GP4BOUNDSAFVERIFY")) {
                    if(head==null || head.epoch()!=1 || head.revision()!=2)
                        throw new IllegalStateException("Expected restored V1 revision and epoch");
                    var backup=new WorkingLedgerBackup(c,ledger);
                    char[] phrase="FixtureBackupOnly2026".toCharArray();
                    byte[] packed=null;
                    try {
                        packed=backup.create(p,phrase);
                        try(var material=backup.material(packed,p,phrase)) {
                            out.putString("record_fingerprint",fingerprint(material));
                        }
                    } finally {
                        Arrays.fill(phrase,'\u0000');
                        if(packed!=null)Arrays.fill(packed,(byte)0);
                    }
                    out.putString("result","PASS");finish(Activity.RESULT_OK,out);return;
                }
                if(head==null || head.epoch()!=0 || head.revision()!=0)throw new IllegalStateException("Empty initialized fixture only");
                var writer=new ConfirmedFactWriter(ledger);
                var owner=new ConfirmedFactWriter.VerifiedScope(p,0,ConfirmedFactWriter.Role.M02);
                var injector=new ConfirmedFactWriter.VerifiedScope(p,0,ConfirmedFactWriter.Role.M03);
                if(fixture.equals("GP4LEGACYV1")) {
                    writer.confirmMeal(owner,"legacy-restored-fact",t,t,meal("2","0","0","9"));
                    char[] phrase="Disposable legacy fence archive".toCharArray();
                    byte[] packed=null;
                    try {
                        var backup=new WorkingLedgerBackup(c,ledger);
                        packed=backup.create(p,phrase);
                        var restore=new WorkingLedgerRestore(c,ledger);
                        var applied=restore.confirm(restore.prepare(packed,p,phrase),phrase);
                        if(applied.newEpoch()!=1 || applied.restoredRevision()!=1)
                            throw new IllegalStateException("Legacy test did not restore a new V1 epoch");
                        out.putString("v1restore","PASS");
                    } catch(java.io.IOException failure){throw new IllegalStateException("V1 fixture restore",failure);}
                    finally{
                        java.util.Arrays.fill(phrase,'\u0000');
                        if(packed!=null)java.util.Arrays.fill(packed,(byte)0);
                    }
                } else if(fixture.equals("GP4ARCHIVERANGE")) {
                    var latest=Instant.parse("2026-02-05T12:30:00Z");
                    var oldest=latest.minus(java.time.Duration.ofDays(2));
                    writer.confirmMeal(owner,"range-newer-entered-first",latest,t,meal("1","0","0","5"));
                    var last=writer.confirmMeal(owner,"range-older-entered-last",oldest,t,meal("2","0","0","9"));
                    if(last.revision()!=2)throw new IllegalStateException("Archive range fixture insert");
                } else if(fixture.equals("GP4ROWCAPTION")) {
                    var n=new FactCodec.Nutrients(null,null,null,null);
                    var first=new FactCodec.Meal(List.of(new FactCodec.MealLine("r","CaptionAlpha","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,n)),null);
                    var second=new FactCodec.Meal(List.of(new FactCodec.MealLine("r","CaptionBeta","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,n)),null);
                    var a=writer.confirmMeal(owner,"caption-first",t,t,first);
                    var b=writer.confirmMeal(owner,"caption-second",t,t,second);
                    if(a.revision()!=1 || b.revision()!=2 || a.factId().equals(b.factId()))
                        throw new IllegalStateException("Two distinct caption fixture records required");
                    out.putString("alpha",a.factId());
                    out.putString("beta",b.factId());
                    out.putString("clock",java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss",java.util.Locale.ROOT)
                        .format(t.atZone(java.time.ZoneId.systemDefault())));
                } else if(fixture.equals("GP4NUTRITION")) {
                    writer.confirmMeal(owner,"nutrition-day-a",t,t,meal("2.50","0","1","10"));
                    writer.confirmMeal(owner,"nutrition-day-b",t,t,meal("1.25","0",null,"20"));
                    var older=t.minus(java.time.Duration.ofDays(10));
                    var last=writer.confirmMeal(owner,"nutrition-older",older,t,meal("4.25","1","2","30"));
                    if(last.revision()!=3)throw new IllegalStateException("Nutrition fixture insert");
                    var reader=new WorkingJournalReader(ledger);
                    var scope=new WorkingJournalReader.ReadScope(p,head.epoch());
                    var period=new WorkingJournalReader.Query(t.minus(java.time.Duration.ofDays(29)),t.plusSeconds(1),1);
                    if(reader.nutrition(scope,head,period)!=null)throw new IllegalStateException("Outdated snapshot accepted");
                    var n=reader.nutrition(scope,ledger.head(p),period);
                    if(n==null || n.tooMany() || n.meals()!=3 || n.carbs().compareTo(new BigDecimal("8"))!=0
                        || n.protein().compareTo(BigDecimal.ONE)!=0 || n.fat()!=null
                        || n.energy().compareTo(new BigDecimal("60"))!=0
                        || !n.missing().equals(new WorkingJournalReader.MissingNutrients(0,0,1,0)))
                        throw new IllegalStateException("Aggregate does not match exact stored rows");
                    out.putString("snapshot","PASS");
                } else {
                    var line=new FactCodec.MealLine("r","tracefixture","fixture","v1",FactCodec.Unit.G,BigDecimal.ONE,
                        new FactCodec.Nutrients(null,null,null,null));
                    var meal=writer.confirmMeal(owner,"transfer-fixture-meal",t,t,new FactCodec.Meal(List.of(line),null));
                    var shot=writer.confirmInjection(injector,"transfer-fixture-injection",t,t,
                        new FactCodec.Injection("fixture",FactCodec.InsulinClass.RAPID,BigDecimal.ONE,meal.factId()));
                    if(meal.revision()!=1 || shot.revision()!=2)throw new IllegalStateException("Fixture insert");
                    if(fixture.equals("GP4BOUNDSAF")) {
                        var backup=new WorkingLedgerBackup(c,ledger);
                        char[] phrase="FixtureBackupOnly2026".toCharArray();
                        byte[] packed=null;
                        try {
                            packed=backup.create(p,phrase);
                            try(var material=backup.material(packed,p,phrase)) {
                                out.putString("record_fingerprint",fingerprint(material));
                            }
                            out.putString("archive_base64",android.util.Base64.encodeToString(packed,android.util.Base64.NO_WRAP));
                        } finally {
                            Arrays.fill(phrase,'\u0000');
                            if(packed!=null)Arrays.fill(packed,(byte)0);
                        }
                        var later=writer.confirmMeal(owner,"ordinary-current-only-test-meal",t,t,meal("1","0","0","5"));
                        if(later.revision()!=3)throw new IllegalStateException("Distinct live journal required");
                    }
                }
            }
            out.putString("result","PASS");finish(Activity.RESULT_OK,out);
        } catch(IOException | RuntimeException e) {
            out.putString("result","FAIL");out.putString("phase",e.getMessage());finish(Activity.RESULT_CANCELED,out);
        }
    }
    private static String fingerprint(WorkingLedgerBackup.Material material) {
        var facts=material.facts();
        if(facts.size()!=2 || !"MEAL".equals(facts.get(0).kind()) || !"INJECTION".equals(facts.get(1).kind())
            || !facts.get(0).id().equals(facts.get(1).linked()))
            throw new IllegalStateException("Expected exactly one meal and its linked injection");
        var key=new StringBuilder();
        for(var row:facts) {
            key.append(row.id()).append('|').append(row.owner()).append('|').append(row.kind()).append('|')
                .append(row.request()).append('|').append(row.digest()).append('|').append(row.epoch()).append('|')
                .append(row.revision()).append('|').append(row.occurred()).append('|').append(row.confirmed())
                .append('|').append(row.linked()).append('\n');
        }
        // Canonical digest is validated when material is read and covers the payload bytes.
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(key.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch(java.security.NoSuchAlgorithmException failure) {
            throw new IllegalStateException("No fixture fingerprint",failure);
        }
    }
    private static BigDecimal number(String s){return s==null?null:new BigDecimal(s);}
    private static FactCodec.Meal meal(String carbs,String protein,String fat,String energy){
        var value=new FactCodec.Nutrients(number(carbs),number(protein),number(fat),number(energy));
        return new FactCodec.Meal(List.of(new FactCodec.MealLine("r","period-fixture","fixture","v1",
            FactCodec.Unit.G,BigDecimal.ONE,value)),null);
    }
}
