package org.glukopapa.v4.lite.source;
import java.time.Instant;
import java.util.Objects;
import org.glukopapa.v4.lite.cgm.CgmIntake;
import org.glukopapa.v4.lite.source.XdripDisplayContract.*;

/** Fixed, read-only source observation. No source approval or medical validation. */
public final class ProviderReadGate {
    private ProviderReadGate(){}
    public interface Port {
        Observed observe();
        DisplayRow readDisplay();
    }
    public static Observation read(String profile,Pin pin,Port port,Instant received,CgmIntake intake){
        Objects.requireNonNull(port);Objects.requireNonNull(received);Objects.requireNonNull(intake);
        if(pin==null)throw new SecurityException("No approved provider pin");
        Observed before=port.observe();
        if(!XdripDisplayContract.match(pin,before).matched())throw new SecurityException("Provider identity refused");
        DisplayRow row=port.readDisplay();
        Observed after=port.observe();
        if(!Objects.equals(before,after)||!XdripDisplayContract.match(pin,after).matched())
            throw new SecurityException("Provider identity changed");
        if(row==null)throw new IllegalStateException("Provider returned no display row");
        return XdripDisplayContract.decode(profile,pin,after,row,received,intake);
    }
}
