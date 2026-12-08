package org.glukopapa.v4.lite.source;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import org.glukopapa.v4.lite.cgm.CgmIntake;

/** Identity binding for a documented display-only source. Matching identity is not validation of glucose data. */
public final class XdripDisplayContract {
    private XdripDisplayContract(){}
    public static final String DEFAULT_PACKAGE="com.eveningoutpost.dexdrip";
    public static final String AUTHORITY=DEFAULT_PACKAGE+".contentprovider";
    public static final String URI="content://"+AUTHORITY+"/bg";
    public static final String SELECTION="bg";
    public static final String SOURCE="xdrip-provider-display-v1";
    public record Pin(String packageName,String authority,String signerSha256,long versionCode,String versionName){
        public Pin{identity(packageName,authority,signerSha256,versionCode,versionName);}
    }
    /** Local continuity marker only; not proof of APK bytes or source trust. */
    public record Installation(String basePath,long updatedAtMillis){}
    public record Observed(String packageName,String authority,String signerSha256,long versionCode,String versionName,int uid,
                           boolean exported,boolean enabled,boolean singleSigner,Installation installation){
        public Observed(String packageName,String authority,String signerSha256,long versionCode,String versionName,int uid,
                        boolean exported,boolean enabled,boolean singleSigner){
            this(packageName,authority,signerSha256,versionCode,versionName,uid,exported,enabled,singleSigner,null);
        }
    }
    public record IdentityMatch(boolean matched,String status){}
    public record DisplayRow(long timestampMs,BigDecimal mgdl,String direction,Boolean upstreamStale,Boolean upstreamReallyStale){}
    public record Observation(CgmIntake.Reading reading,IdentityMatch identity,Boolean upstreamStale,
                              Boolean upstreamReallyStale,boolean historyProven){}
    private static void identity(String pkg,String authority,String cert,long version,String name){
        if(!DEFAULT_PACKAGE.equals(pkg)||!AUTHORITY.equals(authority)||cert==null||
           !cert.matches("[a-f0-9]{64}")||version<1||name==null||!name.matches("[A-Za-z0-9][A-Za-z0-9._+-]{0,79}"))throw new IllegalArgumentException("Unsupported provider identity");
    }
    public static IdentityMatch match(Pin pin,Observed seen){
        if(pin==null)return new IdentityMatch(false,"NO_APPROVED_PIN");
        if(seen==null)return new IdentityMatch(false,"PROVIDER_ABSENT");
        if(!seen.enabled()||!seen.exported()||!seen.singleSigner()||seen.uid()<=0||
           !pin.packageName().equals(seen.packageName())||!pin.authority().equals(seen.authority())||
           !pin.signerSha256().equals(seen.signerSha256())||pin.versionCode()!=seen.versionCode()
           ||!pin.versionName().equals(seen.versionName()))
            return new IdentityMatch(false,"IDENTITY_OR_VERSION_MISMATCH");
        return new IdentityMatch(true,"IDENTITY_MATCH_ONLY");
    }
    public static Observation decode(String profile,Pin pin,Observed seen,DisplayRow row,Instant received,CgmIntake intake){
        var match=match(pin,seen);
        if(!match.matched())throw new SecurityException("Provider not approved");
        Objects.requireNonNull(row);Objects.requireNonNull(received);Objects.requireNonNull(intake);
        if(row.timestampMs()<=0)throw new IllegalArgumentException("Missing timestamp");
        // BestGlucose is a display value, not a raw SGV record. Do not unify the two source IDs.
        // Timestamp-based identity is intentionally confined to this provider; changed values are conflicts.
        var raw=new CgmIntake.Raw("display-"+row.timestampMs(),row.mgdl(),CgmIntake.Unit.MG_DL,
            Instant.ofEpochMilli(row.timestampMs()),row.direction());
        var reading=intake.normalize(new CgmIntake.Source(profile,SOURCE,false),raw,received);
        return new Observation(reading,match,row.upstreamStale(),row.upstreamReallyStale(),false);
    }
}
