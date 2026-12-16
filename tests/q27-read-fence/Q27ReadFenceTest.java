import java.io.IOException;
import java.util.*;

public final class Q27ReadFenceTest {
    static final Q27ReadFence.Cut CUT=new Q27ReadFence.Cut("synthetic",5,10,3);
    static final Q27ReadFence.Cut CHANGED=new Q27ReadFence.Cut("synthetic",5,10,4);
    static Q27ReadFence.Page<String,String> p(Q27ReadFence.Cut c,String next,String... rows) {
        return new Q27ReadFence.Page<>(c,List.of(rows),next);
    }
    static final class Fake implements Q27ReadFence.Reader<String,String> {
        final List<Q27ReadFence.Page<String,String>> pages;
        final Q27ReadFence.Cut finalCut;
        int read=0, head=0;
        Fake(Q27ReadFence.Cut finalCut,List<Q27ReadFence.Page<String,String>> pages){this.finalCut=finalCut;this.pages=pages;}
        public Q27ReadFence.Cut head(){return head++==0?CUT:finalCut;}
        public Q27ReadFence.Page<String,String> page(String c)throws IOException{
            if(read==pages.size())throw new IOException("synthetic read failure");
            if(!Objects.equals(c,read==0?null:pages.get(read-1).next()))throw new IOException("wrong continuation");
            return pages.get(read++);
        }
    }
    static void check(Q27ReadFence.State state,int rows,int maxPages,Q27ReadFence.Cut finalCut,
                      List<Q27ReadFence.Page<String,String>> pages,List<String> want) {
        var result=Q27ReadFence.read(CUT,new Fake(finalCut,pages),x->x,rows,maxPages);
        if(result.state()!=state || !result.rows().equals(want))throw new AssertionError(result.state());
    }
    public static void main(String[] arguments) {
        var empty=List.<String>of();
        check(Q27ReadFence.State.COMPLETE,3,5,CUT,List.of(p(CUT,"a","one"),p(CUT,"b"),p(CUT,null,"two")),List.of("one","two"));
        check(Q27ReadFence.State.STALE,5,5,CUT,List.of(p(CUT,"a","one"),p(CHANGED,null,"two")),empty);
        check(Q27ReadFence.State.STALE,5,5,CHANGED,List.of(p(CUT,null,"one")),empty);
        check(Q27ReadFence.State.DUPLICATE,5,5,CUT,List.of(p(CUT,"a","one"),p(CUT,null,"one")),empty);
        check(Q27ReadFence.State.DUPLICATE,5,5,CUT,List.of(p(CUT,"a"),p(CUT,"a")),empty);
        check(Q27ReadFence.State.BUDGET,1,5,CUT,List.of(p(CUT,"a","one"),p(CUT,null,"two")),empty);
        check(Q27ReadFence.State.BUDGET,5,1,CUT,List.of(p(CUT,"a","one"),p(CUT,null,"two")),empty);
        check(Q27ReadFence.State.UNAVAILABLE,5,5,CUT,List.of(p(CUT,"a","one")),empty);
        System.out.println("V4 Q27 READ FENCE PASS: 8 synthetic assertions; no output after incomplete read");
    }
}
