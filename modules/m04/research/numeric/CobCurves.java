package org.glukopapa.v4.lite.research.cobnumeric;

import org.apache.commons.math3.special.Gamma;

/** Static synthetic reference curves; never linked into a WORK or Android target. */
final class CobCurves {
    private CobCurves(){}
    private static final double GAMMA_T95=gammaT95();
    private static final double LOOP_T95=loopT95();
    enum Model { GAMMA, LOOP_STATIC }
    static double remaining(Model model,double elapsed,double t95) {
        if(model==null||!Double.isFinite(elapsed)||elapsed<0||!Double.isFinite(t95)||t95<1||t95>1440)
            throw new IllegalArgumentException("Synthetic curve input");
        return switch(model){
            case GAMMA -> Gamma.regularizedGammaQ(2,elapsed/t95*GAMMA_T95);
            case LOOP_STATIC -> loopTail(elapsed/t95*LOOP_T95);
        };
    }
    private static double gammaT95(){
        double lo=0,hi=32;
        for(int i=0;i<64;i++){
            double mid=(lo+hi)/2;
            if(Gamma.regularizedGammaQ(2,mid)>.05)lo=mid;else hi=mid;
        }
        return (lo+hi)/2;
    }
    /* Static rate profile referenced from LoopKit CarbMath.swift (MIT); see LICENSE-LoopKit.txt.
       Integrate the remaining trapezoids instead of copying the upstream implementation. */
    private static double segmentTail(double x,double start,double end,double low,double high){
        double left=Math.max(x,start);
        if(left>=end)return 0;
        double height=low+(high-low)*(left-start)/(end-start);
        return (height+high)*(end-left)/2;
    }
    private static double loopTail(double x){
        return (segmentTail(x,0,.15,0,1)+segmentTail(x,.15,.5,1,1)+segmentTail(x,.5,1,1,0))/.675;
    }
    private static double loopT95(){
        double lo=0,hi=1;
        for(int i=0;i<64;i++){
            double mid=(lo+hi)/2;
            if(loopTail(mid)>.05)lo=mid;else hi=mid;
        }
        return (lo+hi)/2;
    }
}
