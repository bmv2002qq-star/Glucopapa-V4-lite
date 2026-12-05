import org.glukopapa.v4.lite.journal.JournalProjection;
import org.glukopapa.v4.lite.journal.JournalProjection.*;
import java.util.List;

public final class JournalProjectionTest {
    static final Stamp BASE=new Stamp("synthetic",0,1), TARGET=new Stamp("synthetic",0,3);
    static int count;
    static Fact f(String id,long v,State s) { return new Fact(id,"synthetic",Kind.MEAL,s,v); }
    static JournalProjection fresh() {
        var j=new JournalProjection(10,10);
        j.replace(BASE,List.of(f("a",1,State.CONFIRMED)),true,true);
        return j;
    }
    static void check(boolean ok,String name) { if(!ok) throw new AssertionError(name); count++; }
    static void reject(Runnable r,String name) {
        try { r.run(); } catch(IllegalArgumentException|IllegalStateException e) { count++; return; }
        throw new AssertionError(name);
    }
    static Page page(List<Change> changes,String cursor) { return new Page(TARGET,1,changes,cursor,cursor==null); }
    public static void main(String[] args) {
        var j=fresh();
        j.begin(TARGET);
        j.append(null,page(List.of(new Change(2,0,f("a",2,State.VOIDED))),"next"));
        check(!j.view().fresh() && j.view().facts().get("a").version()==1,"partial never visible");
        j.append("next",page(List.of(new Change(2,1,f("b",1,State.CONFIRMED))),null));
        check(j.view().fresh() && j.view().stamp().equals(TARGET),"atomic checkpoint");
        check(j.view().facts().get("a").state()==State.VOIDED && j.view().facts().containsKey("b"),"void retained and new fact");
        reject(()->j.append("next",page(List.of(),null)),"closed chain");
        var k=fresh(); k.begin(TARGET);
        k.append(null,page(List.of(new Change(2,0,f("a",2,State.CONFIRMED))),"next"));
        reject(()->k.append("wrong",page(List.of(),null)),"wrong cursor");
        check(!k.view().fresh() && k.view().stamp().equals(BASE) && k.view().facts().get("a").version()==1,"discard buffer");
        var l=fresh(); l.begin(TARGET);
        reject(()->l.append(null,page(List.of(new Change(2,0,f("a",3,State.CONFIRMED))),null)),"missing version");
        var m=fresh(); m.begin(TARGET);
        reject(()->m.append(null,page(List.of(new Change(2,0,f("b",1,State.CONFIRMED)),new Change(2,0,f("c",1,State.CONFIRMED))),null)),"duplicate key");
        var n=fresh(); n.begin(TARGET);
        reject(()->n.append(null,page(List.of(new Change(2,0,new Fact("x","other",Kind.MEAL,State.CONFIRMED,1))),null)),"other profile");
        var o=fresh(); o.begin(TARGET);
        o.append(null,page(List.of(new Change(2,0,f("b",1,State.CONFIRMED))),"next"));
        reject(()->o.append("next",page(List.of(new Change(2,1,f("c",1,State.CONFIRMED))),"next")),"cursor loop");
        var p=fresh();
        reject(()->p.begin(new Stamp("synthetic",1,1)),"restore requires full snapshot");
        check(!p.view().fresh(),"restore stale");
        p.replace(new Stamp("synthetic",1,1),List.of(),true,true);
        check(p.view().fresh() && p.view().facts().isEmpty(),"full restore");
        var q=fresh(); reject(()->q.begin(new Stamp("other",0,2)),"profile requires snapshot");
        check(q.view().facts().isEmpty() && q.view().stamp()==null,"no cross profile cache");
        var r=fresh(); reject(()->r.replace(BASE,List.of(),false,true),"incomplete snapshot");
        check(!r.view().fresh(),"incomplete stale");
        var s=fresh(); s.begin(TARGET); s.append(null,page(List.of(),null));
        check(s.view().fresh() && s.view().stamp().revision()==3,"revision gaps legal");
        var t=new JournalProjection(1,1); t.replace(BASE,List.of(f("a",1,State.CONFIRMED)),true,true); t.begin(TARGET);
        reject(()->t.append(null,page(List.of(new Change(2,0,f("b",1,State.CONFIRMED))),null)),"capacity");
        check(!t.view().fresh() && t.view().facts().size()==1,"capacity rollback");
        var u=new JournalProjection(10,1); u.replace(BASE,List.of(f("a",1,State.CONFIRMED)),true,true); u.begin(TARGET);
        u.append(null,page(List.of(new Change(2,0,f("b",1,State.CONFIRMED))),"next"));
        reject(()->u.append("next",page(List.of(),null)),"page limit");
        var v=fresh(); v.begin(TARGET);
        reject(()->v.append(null,new Page(new Stamp("synthetic",0,4),1,List.of(),null,true)),"snapshot mismatch");
        var w=fresh(); w.begin(TARGET);
        reject(()->w.append(null,new Page(TARGET,0,List.of(),null,true)),"checkpoint mismatch");
        System.out.println("PASS JournalProjection "+count+"/"+count);
    }
}
