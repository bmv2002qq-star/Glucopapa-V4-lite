package org.glukopapa.v4.lite.working;

import android.database.sqlite.SQLiteDatabase;
import java.util.Objects;
import java.util.function.Supplier;

/** Use the verified correction, not a standalone decoding of the amendment table. */
final class WorkingCorrectionJournalProjection implements WorkingJournalReader.Projection {
    private final Supplier<String> owner;
    WorkingCorrectionJournalProjection(Supplier<String> owner){this.owner=Objects.requireNonNull(owner);}

    @Override public WorkingJournalReader.ProjectedSnapshot open(SQLiteDatabase db,WorkingJournalReader.ReadScope base,long revision) {
        var projection=new WorkingCorrectionProjection(db,owner);
        var stamp=projection.openPinned(base.profile());
        if(stamp==null || stamp.epoch()!=base.epoch() || stamp.factRevision()!=revision)return null;
        return new WorkingJournalReader.ProjectedSnapshot(){
            @Override public long correctionSequence(){return stamp.correctionSequence();}
            @Override public WorkingJournalReader.Effective apply(WorkingJournalReader.Fact original){
                var view=projection.readPinned(stamp,original.id());
                if(view.original()==null || !original.id().equals(view.original().factId())
                    || !original.occurred().equals(view.original().when())
                    || !original.payload().equals(view.original().payload()))return damaged();
                return switch(view.status()){
                    case ORIGINAL,AMENDED -> view.effective()!=null && original.id().equals(view.effective().factId())
                        && original.occurred().equals(view.effective().when())
                        ? new WorkingJournalReader.Effective(WorkingJournalReader.EffectiveStatus.VISIBLE,view.effective().payload(),
                            view.status()==WorkingCorrectionProjection.Status.AMENDED)
                        : damaged();
                    case VOIDED -> new WorkingJournalReader.Effective(WorkingJournalReader.EffectiveStatus.VOIDED,null);
                    default -> damaged();
                };
            }
        };
    }

    private static WorkingJournalReader.Effective damaged(){
        return new WorkingJournalReader.Effective(WorkingJournalReader.EffectiveStatus.DAMAGED,null);
    }
}
