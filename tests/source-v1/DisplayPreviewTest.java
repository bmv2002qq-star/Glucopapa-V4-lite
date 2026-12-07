import java.math.BigDecimal;
import java.time.*;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.source.DisplaySourceStatus;
import org.glukopapa.v4.lite.source.XdripDisplayContract.DisplayRow;
import static org.glukopapa.v4.lite.source.DisplaySourceStatus.State.*;

public final class DisplayPreviewTest {
    static final Clock NOW=Clock.fixed(ProviderReadGateTest.T, ZoneOffset.UTC);
    static final Duration TTL=Duration.ofMinutes(10);
    static void require(boolean ok) { if(!ok) throw new AssertionError("Unexpected preview"); }

    public static void main(String[] args) {
        var intake=new CgmIntake(Duration.ZERO);
        var recent=new ProviderReadGateTest.Fake();
        var result=DisplaySourceStatus.preview("fixture",ProviderReadGateTest.PIN,recent,NOW,TTL,intake);
        require(result.status().state()==RECENT_DISPLAY_ONLY &&
                result.displayMgDl().compareTo(new BigDecimal("180"))==0 &&
                result.status().measuredAt().equals(NOW.instant()) && !result.status().historyProven());
        var stale=new ProviderReadGateTest.Fake();
        stale.row=new DisplayRow(NOW.instant().minusSeconds(601).toEpochMilli(),new BigDecimal("180"),null,false,false);
        var unknown=new ProviderReadGateTest.Fake();
        unknown.row=new DisplayRow(NOW.instant().toEpochMilli(),new BigDecimal("180"),null,null,false);
        var changed=new ProviderReadGateTest.Fake();
        changed.after=ProviderReadGateTest.CHANGED;
        var invalid=new ProviderReadGateTest.Fake();
        invalid.row=new DisplayRow(NOW.instant().toEpochMilli(),BigDecimal.ZERO,null,false,false);
        var expected=new DisplaySourceStatus.State[]{STALE_DISPLAY_ONLY,FRESHNESS_UNKNOWN,IDENTITY_CHANGED,INVALID_SAMPLE};
        var failures=new ProviderReadGateTest.Fake[]{stale,unknown,changed,invalid};
        for(int i=0;i<failures.length;i++){
            var failure=DisplaySourceStatus.preview("fixture",ProviderReadGateTest.PIN,failures[i],NOW,TTL,intake);
            require(failure.status().state()==expected[i] && failure.displayMgDl()==null);
        }
        var unconfigured=new ProviderReadGateTest.Fake();
        require(DisplaySourceStatus.preview("fixture",null,unconfigured,NOW,TTL,intake).displayMgDl()==null &&
                unconfigured.reads==0 && intake.snapshot("fixture").isEmpty());
        System.out.println("PASS fresh preview only, four fail-closed cases, no pin/no reads, no persisted observation");
    }
}
