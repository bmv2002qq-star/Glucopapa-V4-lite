package org.glukopapa.v4.lite.m01;

/** Host check of the precise production focus fence; not a split-screen runtime proof. */
public final class NutritionFocusTest {
    public static void main(String[] args) {
        var focus = new WorkingJournalActivity.NutritionFocus();
        focus.start(true);
        long first = focus.token();
        require(focus.allows(first), "focused start allows its own aggregate");
        require(!focus.change(false), "losing focus never requests an aggregate");
        require(!focus.focused() && !focus.allows(first), "loss invalidates old aggregate without stopping");
        long blurred = focus.token();
        require(!focus.change(false) && !focus.allows(blurred), "duplicate loss cannot expose aggregates");
        require(focus.change(true), "regain must request a freshly authorized page");
        long fresh = focus.token();
        require(!focus.allows(first) && !focus.allows(blurred) && focus.allows(fresh),
            "only the newly requested aggregate is accepted");
        require(!focus.change(true) && focus.allows(fresh), "duplicate gain cannot launch another read");
        focus.stop();
        require(!focus.allows(fresh), "background lifecycle invalidates in-flight results");
        focus.start(false);
        long starting = focus.token();
        require(!focus.allows(starting) && focus.change(true) && !focus.allows(starting),
            "initial non-focused state cannot show its own result on gain");
        System.out.println("PASS nutrition focus loss, fresh request on regain, stale callbacks and repeat events");
    }

    private static void require(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }
}
