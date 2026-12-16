package org.glukopapa.v4.lite.cgm;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Synthetic data, no connection to xDrip or the network. */
public final class ArchiveReviewFixture {
    private ArchiveReviewFixture(){}
    public static XdripSgvAdapter.HistoryReview review(String profile, Instant measured, Instant now) {
        var anchor=new XdripSgvAdapter.HistoryAnchor(measured,now,new BigDecimal("142"));
        return XdripSgvAdapter.reviewHistoryV2(profile,List.<Map<String,?>>of(
            Map.of("date",measured.toEpochMilli(),"sgv",142,"direction","Flat"),
            Map.of("date",measured.minusSeconds(60).toEpochMilli(),"sgv",128,"direction","Flat")),
            anchor,now,new CgmIntake(Duration.ZERO));
    }
}
