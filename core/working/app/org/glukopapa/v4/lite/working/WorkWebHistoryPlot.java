package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import android.view.MotionEvent;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.List;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Detached point plot. No clinical bands, interpolation, forecast, or input to the working journal. */
final class WorkWebHistoryPlot extends View {
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<WorkWebHistoryArchive.Point> points=List.of();
    private long now;
    private WorkWebHistoryArchive.Period period=WorkWebHistoryArchive.Period.DAY;
    private boolean mmol;
    private float fingerX=Float.NaN;
    private WorkWebHistoryArchive.Point highlighted;
    private Consumer<WorkWebHistoryArchive.Point> onPoint;
    WorkWebHistoryPlot(Context c){
        super(c);displayMmol(false);
        setSaveEnabled(false);
        setFocusable(true);
        setOnClickListener(v->selectAtLastTouch());
    }
    void setOnPoint(Consumer<WorkWebHistoryArchive.Point> callback){onPoint=Objects.requireNonNull(callback);}
    @Override public boolean onTouchEvent(MotionEvent event){
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN,MotionEvent.ACTION_CANCEL -> fingerX=Float.NaN;
            case MotionEvent.ACTION_UP -> fingerX=event.getX();
            default -> {}
        }
        return super.onTouchEvent(event);
    }
    private float xFor(WorkWebHistoryArchive.Point p,float left,float right){
        return left+(right-left)*(1f-(now-p.measuredMs())/(float)period.millis);
    }
    private void selectAtLastTouch(){
        float x=fingerX;fingerX=Float.NaN;
        if(points.isEmpty()||onPoint==null)return;
        var chosen=points.get(0); // SQLite orders newest first; keyboard selection opens it.
        if(Float.isFinite(x)){
            float dp=getResources().getDisplayMetrics().density;
            float l=37*dp,r=getWidth()-12*dp;
            if(r>l){
                float best=Math.abs(x-xFor(chosen,l,r));
                for(var p:points){
                    var distance=Math.abs(x-xFor(p,l,r));
                    if(distance<best){best=distance;chosen=p;}
                }
            }
        }
        highlighted=chosen;invalidate();onPoint.accept(chosen);
    }
    void displayMmol(boolean enabled){
        mmol=enabled;
        setContentDescription("График неподтверждённой веб-истории, "+(mmol?"ммоль/л":"мг/дл"));
        invalidate();
    }
    private static String mmolLabel(BigDecimal raw){
        // Display only: retain the original mg/dL in the archive and throughout source checks.
        return raw.divide(BigDecimal.valueOf(18),1,RoundingMode.HALF_UP).toPlainString().replace('.',',');
    }
    static String display(BigDecimal raw,boolean mmol){
        return mmol?mmolLabel(raw)+" ммоль/л":raw.stripTrailingZeros().toPlainString()+" mg/dL";
    }
    private String axis(int raw){return mmol?mmolLabel(BigDecimal.valueOf(raw)):Integer.toString(raw);}
    void show(List<WorkWebHistoryArchive.Point> p,long end,WorkWebHistoryArchive.Period selected){
        points=List.copyOf(p);now=end;period=selected;highlighted=null;fingerX=Float.NaN;invalidate();
    }
    void clear(){points=List.of();now=0;highlighted=null;fingerX=Float.NaN;invalidate();}
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        if(points.isEmpty())return;
        float dp=getResources().getDisplayMetrics().density;
        float l=37*dp,r=getWidth()-12*dp,t=14*dp,b=getHeight()-24*dp;
        if(r<=l || b<=t)return;
        int lo=points.stream().mapToInt(WorkWebHistoryArchive.Point::mgDl).min().orElseThrow();
        int hi=points.stream().mapToInt(WorkWebHistoryArchive.Point::mgDl).max().orElseThrow();
        if(hi-lo<20){lo=Math.max(0,lo-10);hi+=10;}
        canvas.drawColor(Color.rgb(248,249,252));
        ink.setColor(Color.GRAY);ink.setStrokeWidth(dp);
        canvas.drawLine(l,t,l,b,ink);canvas.drawLine(l,b,r,b,ink);
        ink.setColor(Color.DKGRAY);ink.setTextSize(11*dp);
        canvas.drawText(axis(hi),2*dp,t+4*dp,ink);canvas.drawText(axis(lo),2*dp,b,ink);
        canvas.drawText("−"+period.hours+" ч",l,b+16*dp,ink);canvas.drawText("сейчас",r-42*dp,b+16*dp,ink);
        ink.setColor(Color.rgb(64,79,161));
        for(var p:points){
            float x=xFor(p,l,r);
            float y=b-(b-t)*(p.mgDl()-lo)/(hi-lo);
            canvas.drawCircle(x,y,3*dp,ink);
            if(p.equals(highlighted)){
                ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(2*dp);
                canvas.drawCircle(x,y,6*dp,ink);ink.setStyle(Paint.Style.FILL);
            }
        }
    }
}
