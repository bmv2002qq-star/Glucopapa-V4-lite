package org.glukopapa.v4.lite.research.cob;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;

/** Host-only fixture admission; no patient input, Android data source, or therapeutic model. */
public final class SyntheticSnapshotResidual {
    private static final int ROW_LIMIT=500;
    private static final long MAX_REVISION=9_007_199_254_740_991L;
    private SyntheticSnapshotResidual(){}

    public record Cut(String fixture,String digest,long inputRevision,long restoreEpoch,long settingsRevision,
                      Instant asOf,Instant validUntil,long fromTick,long asOfTick){}
    public record Row(String factId,String rowId,long recordVersion,long tick,BigDecimal amount,String parameterVersion){}
    public record Expected(Cut cut,SyntheticResidual.Curve curve,List<Row> rows,boolean complete){
        public Expected {rows=boundedCopy(rows);}
    }
    public record Submitted(Cut cut,List<Row> rows){
        public Submitted {rows=boundedCopy(rows);}
    }
    public enum Status{POINT,RANGE,UNKNOWN}
    public enum Reason{VERIFIED_FIXTURE,INVALID,STALE,INCOMPLETE,MISMATCH,UNKNOWN_AMOUNT}
    public record Outcome(Status status,Reason reason,String curveVersion,BigDecimal low,BigDecimal high){}
    private record RowKey(String factId,String rowId){}
    private record FactVersion(long version,long tick){}

    private static List<Row> boundedCopy(List<Row> rows){
        return rows==null || rows.size()>ROW_LIMIT ? null
            : java.util.Collections.unmodifiableList(new ArrayList<>(rows));
    }
    private static boolean key(String text){return text!=null && text.matches("[A-Za-z0-9._-]{1,80}");}
    private static boolean revision(long n){return n>=0 && n<=MAX_REVISION;}
    private static boolean valid(Cut cut){
        return cut!=null && cut.fixture()!=null && cut.fixture().matches("qa-[A-Za-z0-9._-]{1,77}")
            && cut.digest()!=null && cut.digest().matches("[0-9a-f]{64}") && revision(cut.inputRevision())
            && revision(cut.restoreEpoch()) && revision(cut.settingsRevision())
            && cut.asOf()!=null && cut.validUntil()!=null && cut.asOf().isBefore(cut.validUntil())
            && cut.fromTick()>=0 && cut.asOfTick()>=cut.fromTick();
    }
    private static Outcome unknown(Reason reason){return new Outcome(Status.UNKNOWN,reason,null,null,null);}
    private static HashMap<RowKey,Row> inventory(List<Row> rows,Cut cut,String version){
        if(rows==null || rows.size()>ROW_LIMIT)return null;
        var index=new HashMap<RowKey,Row>();
        var facts=new HashMap<String,FactVersion>();
        for(var row:rows){
            if(row==null || !key(row.factId()) || !key(row.rowId()) || !revision(row.recordVersion())
                || row.recordVersion()<1 || !version.equals(row.parameterVersion())
                || row.tick()<cut.fromTick() || row.tick()>=cut.asOfTick())return null;
            var amount=row.amount();
            if(amount!=null && (amount.signum()<0 || amount.precision()>18 || amount.scale()<0 || amount.scale()>9))return null;
            var mark=new FactVersion(row.recordVersion(),row.tick());
            var previous=facts.putIfAbsent(row.factId(),mark);
            if(previous!=null && !previous.equals(mark))return null;
            if(index.putIfAbsent(new RowKey(row.factId(),row.rowId()),row)!=null)return null;
        }
        return index;
    }

    static boolean sameCurrent(Expected basis,Expected current,String parameterVersion){
        if(basis==null || current==null || !basis.complete() || !current.complete()
                || !valid(current.cut()) || !basis.cut().equals(current.cut())
                || !Objects.equals(basis.curve(),current.curve()))return false;
        var saved=inventory(basis.rows(),basis.cut(),parameterVersion);
        return saved!=null && saved.equals(inventory(current.rows(),current.cut(),parameterVersion));
    }

    /** Expected is pinned by an independent in-process fixture, never constructed from Submitted. */
    public static Outcome evaluate(Expected expected,Submitted offered,Instant now){
        return evaluateWithParameterVersion(expected,offered,now,
            expected==null || expected.curve()==null ? null : expected.curve().version());
    }
    static Outcome evaluateWithParameterVersion(Expected expected,Submitted offered,Instant now,String parameterVersion){
        if(expected==null || offered==null || now==null || expected.curve()==null
            || !key(parameterVersion) || !valid(expected.cut()) || !valid(offered.cut()))return unknown(Reason.INVALID);
        var cut=expected.cut();
        if(now.isBefore(cut.asOf()) || !now.isBefore(cut.validUntil()))return unknown(Reason.STALE);
        if(!cut.equals(offered.cut()))return unknown(Reason.MISMATCH);
        if(!expected.complete() || cut.asOfTick()-cut.fromTick()<expected.curve().bands().size())
            return unknown(Reason.INCOMPLETE);
        String model=expected.curve().version();
        var pinned=inventory(expected.rows(),cut,parameterVersion);
        var supplied=inventory(offered.rows(),cut,parameterVersion);
        if(pinned==null || supplied==null)return unknown(Reason.INVALID);
        // Exact BigDecimal and row metadata comparison; no offered parameters repair a protected cut.
        if(!pinned.equals(supplied))return unknown(Reason.MISMATCH);
        var batch=new ArrayList<SyntheticResidual.Row>(pinned.size());
        for(var row:expected.rows())batch.add(new SyntheticResidual.Row("fixture-"+batch.size(),row.tick(),row.amount()));
        var value=SyntheticResidual.evaluate(expected.curve(),new SyntheticResidual.Batch(cut.fromTick(),cut.asOfTick(),true,batch));
        return switch(value.status()){
            case POINT,RANGE -> new Outcome(value.status()==SyntheticResidual.Status.POINT?Status.POINT:Status.RANGE,
                Reason.VERIFIED_FIXTURE,model,Objects.requireNonNull(value.low()),Objects.requireNonNull(value.high()));
            case UNKNOWN_AMOUNT -> unknown(Reason.UNKNOWN_AMOUNT);
            case UNKNOWN_HISTORY -> unknown(Reason.INCOMPLETE);
            case INVALID -> unknown(Reason.INVALID);
        };
    }
}
