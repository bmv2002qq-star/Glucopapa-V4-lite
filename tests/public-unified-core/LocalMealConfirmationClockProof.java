package org.glukopapa.v4.lite.working;

import java.time.Instant;

public final class LocalMealConfirmationClockProof {
    interface Action {void run();}
    static void refuse(Action action){
        try{action.run();}catch(IllegalArgumentException expected){return;}
        throw new AssertionError("Unexpected clock acceptance");
    }
    public static void main(String[] args){
        var t=Instant.parse("2026-01-02T12:00:00Z");
        long mono=135_000;
        var valid=t.plusMillis(119_999);
        if(!valid.equals(LocalMealConfirmationClock.checked(t,mono,valid,mono+119_999)))
            throw new AssertionError("A current review was not retained exactly");
        if(!t.plusSeconds(5).equals(LocalMealConfirmationClock.checked(t,mono,t.plusSeconds(5),mono)))
            throw new AssertionError("Specified format jitter edge");
        refuse(()->LocalMealConfirmationClock.checked(t,mono,t.plusSeconds(120),mono+120_000));
        refuse(()->LocalMealConfirmationClock.checked(t,mono,t.plusSeconds(3600),mono+500));
        refuse(()->LocalMealConfirmationClock.checked(t,mono,t.minusMillis(1),mono+500));
        refuse(()->LocalMealConfirmationClock.checked(t,mono,t,mono-1));
        refuse(()->LocalMealConfirmationClock.checked(t,-1,t,mono));
        refuse(()->LocalMealConfirmationClock.checked(null,mono,t,mono));
        System.out.println("GP178 LOCAL MEAL CONFIRMATION CLOCK PASS 8/8");
    }
}
