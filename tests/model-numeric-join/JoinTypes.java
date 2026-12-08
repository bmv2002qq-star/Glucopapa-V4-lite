package org.glukopapa.v4.lite.research.join;

import java.time.Instant;

/** Only a host test envelope, not the Android or WORK data contract. */
public final class JoinTypes {
    private JoinTypes(){}
    public record Cut(String scope,String id,long epoch,long revision,long settings,String digest,Instant at,Instant end){}
    public record MealRow(String id,long version,Instant at,Double carbFixtureGrams){}
    public record ShotRow(String id,long version,long recordedRevision,Instant at,Instant confirmed,boolean basal,
                          java.math.BigDecimal fixtureQuanta){}
    public record ModelRows(Cut cut,boolean covered,java.util.List<MealRow> meals,java.util.List<ShotRow> shots){
        public ModelRows{meals=java.util.List.copyOf(meals);shots=java.util.List.copyOf(shots);}
    }
    public enum Role { COB, IOB }
    public enum Units { FIXTURE_GRAMS, FIXTURE_QUANTA }
    public record Signal(Role role,Cut cut,String source,String parameters,Units unit,
                         Double low,Double center,Double high){}
}
