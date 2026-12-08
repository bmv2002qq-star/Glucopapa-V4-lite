package org.glukopapa.v4.lite.research.iobnumeric;

/** Synthetic reference. Integrates the normalized public exponential rate instead of dividing by a vanishing term. */
final class IobCurve {
    private static final int N=1024;
    private IobCurve(){}
    record Shape(double remainder,double rate){}
    static final class Kernel {
        private final int duration;
        private final double lambda;
        private final double norm;
        Kernel(int duration,double peak){
            if(duration<300||duration>480||!Double.isFinite(peak)||peak<50||peak>120||peak>=duration/2.0)
                throw new IllegalArgumentException("Invalid synthetic parameters");
            this.duration=duration;
            // OpenAPS/oref0 exponential rate (MIT). Derive decay from the stationary point of the rate.
            this.lambda=duration*(1/peak-1/(duration-peak));
            this.norm=integral(0,1);
            if(!Double.isFinite(norm)||norm<=0)throw new IllegalArgumentException("Invalid rate normalization");
        }
        private double density(double x){return x*(1-x)*Math.exp(-lambda*x);}
        private double integral(double from,double to){
            double step=(to-from)/N;
            double sum=density(from)+density(to);
            for(int i=1;i<N;i++)sum+=(i%2==0?2:4)*density(from+i*step);
            return sum*step/3;
        }
        Shape at(double age){
            if(!Double.isFinite(age)||age<0)throw new IllegalArgumentException("Invalid synthetic time");
            if(age==0)return new Shape(1,0);
            if(age>=duration)return new Shape(0,0);
            double x=age/duration;
            return new Shape(integral(x,1)/norm,density(x)/norm/duration);
        }
    }
}
