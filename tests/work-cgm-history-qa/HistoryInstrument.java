package org.glukopapa.v4.lite.working;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.cgm.XdripSgvAdapter;
import org.glukopapa.v4.lite.source.XdripDisplayContract;
import static org.glukopapa.v4.lite.working.WorkingCgmStore.*;

public final class HistoryInstrument extends Instrumentation {
    private static final String APP = "org.glukopapa.v4.lite.qa.history";
    private static final String PROFILE = "synthetic-history-only";
    private static final String CERT = "ab".repeat(32);
    private static final Source SYNTHETIC = new Source("org.glukopapa.synthetic", "org.glukopapa.synthetic.history", CERT, 1,"fixture-release-1","1".repeat(64));
    private record Fixture(Sample sample) {}

    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    private static void require(boolean good, String phase) {
        if (!good) throw new IllegalStateException(phase);
    }
    private static Disposition accept(WorkingCgmStore store, Object source) {
        if (!(source instanceof Fixture fixture)) throw new SecurityException("Not an in-process fixture");
        return store.remember(PROFILE, SYNTHETIC, fixture.sample());
    }
    private static void reject(WorkingCgmStore store, Object source) {
        try { accept(store, source); }
        catch (SecurityException expected) { return; }
        throw new IllegalStateException("Unexpected history admission");
    }
    private static long rowCount(WorkingCgmStore store) {
        try (var rows = store.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM cgm_reading", null)) {
            require(rows.moveToFirst(), "History count");
            return rows.getLong(0);
        }
    }

    @Override public void onStart() {
        var report = new Bundle();
        var context = getTargetContext();
        if (!APP.equals(context.getPackageName()) || !"ranchu".equals(Build.HARDWARE) || Build.VERSION.SDK_INT != 36) {
            report.putString("phase", "Requires dedicated emulator and test package");
            finish(Activity.RESULT_CANCELED, report);
            return;
        }
        try {
            Instant now = Instant.ofEpochMilli(1_760_000_000_000L);
            long t = now.toEpochMilli();
            var intake = new CgmIntake(Duration.ZERO);
            String pack = XdripDisplayContract.DEFAULT_PACKAGE, auth = XdripDisplayContract.AUTHORITY;
            var display = XdripDisplayContract.decode(PROFILE, new XdripDisplayContract.Pin(pack, auth, CERT, 1, "fixture-release"),
                    new XdripDisplayContract.Observed(pack, auth, CERT, 1, "fixture-release", 12345, true, true, true),
                    new XdripDisplayContract.DisplayRow(t-2000, new BigDecimal("125.50"), "Flat", false, false), now, intake);
            var web = XdripSgvAdapter.decode(PROFILE, List.<Map<String, ?>>of(Map.of(
                    "type", "sgv", "_id", "web-only", "date", t-2000, "sgv", new BigDecimal("125.50"), "verified", true)), now, intake);
            require(!display.historyProven() && display.identity().matched() && !web.historyProven()
                    && web.readings().size() == 1, "Decoder evidence preconditions");
            var one = new Sample("qa-one", new BigDecimal("121.50"), Unit.MG_DL, t-2000, t);
            var two = new Sample("qa-two", new BigDecimal("6.20"), Unit.MMOL_L, t-1000, t);
            try (var store = new WorkingCgmStore(context)) {
                require(rowCount(store) == 0, "Expected empty isolated history");
                reject(store, display); reject(store, web);
                require(rowCount(store) == 0, "Decoder inputs must not write any history");
                require(accept(store, new Fixture(one)) == Disposition.INSERTED
                        && accept(store, new Fixture(two)) == Disposition.INSERTED, "Two authorized fixture writes");
            }
            try (var store = new WorkingCgmStore(context)) {
                require(accept(store, new Fixture(one)) == Disposition.DUPLICATE, "Replay after reopen");
                require(accept(store, new Fixture(new Sample(one.event(), BigDecimal.ONE, one.unit(),
                        one.measuredMs(), one.receivedMs()))) == Disposition.CONFLICT, "Conflict after reopen");
                require(rowCount(store) == 2 && store.window(PROFILE, SYNTHETIC, t-3000, t+1, 4).samples().equals(List.of(two, one)),
                        "Exact persisted fixture rows in descending time order");
            }
            report.putString("result", "PASS");
            report.putString("evidence", "Display and unauthenticated SGV wrote zero rows; two synthetic rows survived reopen and replay or conflict");
        } catch (RuntimeException error) {
            report.putString("phase", error.getClass().getSimpleName() + ": " + error.getMessage());
        } finally {
            context.deleteDatabase(DB);
        }
        finish(report.containsKey("result") ? Activity.RESULT_OK : Activity.RESULT_CANCELED, report);
    }
}
