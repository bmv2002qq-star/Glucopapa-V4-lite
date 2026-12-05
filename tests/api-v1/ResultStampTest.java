import org.glukopapa.v4.lite.contract.ResultStamp;
import org.glukopapa.v4.lite.contract.ResultStamp.*;

public final class ResultStampTest {
    private static final String A = "a".repeat(64), B = "b".repeat(64);
    private static final String START="2026-01-02T00:00:00Z", END="2026-01-02T00:01:00Z",
        NOW="2026-01-02T00:00:30Z", PROOF="synthetic-proof";
    private static int count;
    private static Metadata m(Model model, Scope scope, Status status, String profile, String version,
        String digest, long input, long epoch, long settings, String start, String end, String proof) {
        return new Metadata(model,scope,status,profile,version,digest,input,epoch,settings,start,end,proof);
    }
    private static Expected e(Model model, Scope scope, String profile, String version, String digest,
        long input, long epoch, long settings, String snapshot, String now, String proof) {
        return new Expected(model,scope,profile,version,digest,input,epoch,settings,snapshot,now,proof);
    }
    private static void check(String label, Decision wanted, Metadata m, Expected e) {
        Decision actual = ResultStamp.check(m,e);
        if (actual != wanted) throw new AssertionError(label+": expected "+wanted+" got "+actual);
        count++;
    }
    public static void main(String[] args) {
        Metadata base=m(Model.COB,Scope.TEST,Status.MODEL_ESTIMATE,"p","v",A,3,0,1,START,END,PROOF);
        Expected good=e(Model.COB,Scope.TEST,"p","v",A,3,0,1,START,NOW,PROOF);
        check("match",Decision.METADATA_MATCH,base,good);
        check("profile",Decision.STALE,base,e(Model.COB,Scope.TEST,"other","v",A,3,0,1,START,NOW,PROOF));
        check("version",Decision.STALE,base,e(Model.COB,Scope.TEST,"p","v2",A,3,0,1,START,NOW,PROOF));
        check("digest",Decision.STALE,base,e(Model.COB,Scope.TEST,"p","v",B,3,0,1,START,NOW,PROOF));
        check("input",Decision.STALE,base,e(Model.COB,Scope.TEST,"p","v",A,4,0,1,START,NOW,PROOF));
        check("restore",Decision.STALE,base,e(Model.COB,Scope.TEST,"p","v",A,3,1,1,START,NOW,PROOF));
        check("settings",Decision.STALE,base,e(Model.COB,Scope.TEST,"p","v",A,3,0,2,START,NOW,PROOF));
        check("expired exactly",Decision.STALE,base,e(Model.COB,Scope.TEST,"p","v",A,3,0,1,START,END,PROOF));
        check("before expiry",Decision.METADATA_MATCH,base,e(Model.COB,Scope.TEST,"p","v",A,3,0,1,START,"2026-01-02T00:00:59.999999999Z",PROOF));
        check("future result",Decision.STALE,base,e(Model.COB,Scope.TEST,"p","v",A,3,0,1,"2026-01-01T23:59:59.999999999Z",NOW,PROOF));
        check("missing proof",Decision.NOT_PROVEN,base,e(Model.COB,Scope.TEST,"p","v",A,3,0,1,START,NOW,null));
        check("other proof",Decision.NOT_PROVEN,base,e(Model.COB,Scope.TEST,"p","v",A,3,0,1,START,NOW,"other"));
        check("scope",Decision.SCOPE_MISMATCH,base,e(Model.COB,Scope.RESEARCH,"p","v",A,3,0,1,START,NOW,PROOF));
        check("model",Decision.SCOPE_MISMATCH,base,e(Model.IOB,Scope.TEST,"p","v",A,3,0,1,START,NOW,PROOF));
        check("calc research",Decision.SCOPE_MISMATCH,m(Model.CALC,Scope.RESEARCH,Status.MODEL_ESTIMATE,"p","v",A,3,0,1,START,END,PROOF),
            e(Model.CALC,Scope.RESEARCH,"p","v",A,3,0,1,START,NOW,PROOF));
        for(Status status:new Status[]{Status.UNKNOWN,Status.INVALID,Status.STALE}) {
            check(status.name(),Decision.NOT_AVAILABLE,m(Model.COB,Scope.TEST,status,"p","v",A,3,0,1,START,END,null),good);
        }
        for(String t:new String[]{"2026-02-29T00:00:00Z","2026-01-02T00:00:60Z","2026-01-02T24:00:00Z","0000-01-01T00:00:00Z","2026-01-02T00:00:00+00:00"}) {
            check("bad time "+t,Decision.INVALID,m(Model.COB,Scope.TEST,Status.MODEL_ESTIMATE,"p","v",A,3,0,1,t,END,PROOF),good);
        }
        check("negative revision",Decision.INVALID,base,e(Model.COB,Scope.TEST,"p","v",A,-1,0,1,START,NOW,PROOF));
        check("oversize revision",Decision.INVALID,base,e(Model.COB,Scope.TEST,"p","v",A,9007199254740992L,0,1,START,NOW,PROOF));
        check("bad digest",Decision.INVALID,base,e(Model.COB,Scope.TEST,"p","v","bad",3,0,1,START,NOW,PROOF));
        check("clock rollback",Decision.INVALID,base,e(Model.COB,Scope.TEST,"p","v",A,3,0,1,NOW,START,PROOF));
        check("null metadata",Decision.INVALID,null,good);
        check("null expected",Decision.INVALID,base,null);
        System.out.println("PASS ResultStamp "+count+"/"+count);
    }
}
