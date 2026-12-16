import java.io.IOException;
import java.util.*;
import java.util.function.Function;

/** Non-production prototype: acquire one bounded read cut or return no records. */
final class Q27ReadFence {
    record Cut(String profile, long epoch, long revision, long corrections) {
        Cut {
            if (profile == null || profile.isBlank() || epoch < 0 || revision < 0 || corrections < 0)
                throw new IllegalArgumentException("Invalid read cut");
        }
    }
    record Page<T,C>(Cut cut, List<T> rows, C next) {}
    interface Reader<T,C> {
        Cut head() throws IOException;
        Page<T,C> page(C continuation) throws IOException;
    }
    enum State { COMPLETE, STALE, DUPLICATE, BUDGET, UNAVAILABLE }
    record Read<T>(State state, List<T> rows) {
        Read { rows=List.copyOf(rows); }
    }
    private static <T> Read<T> refuse(State state){return new Read<>(state,List.of());}

    static <T,C> Read<T> read(Cut expected, Reader<T,C> input, Function<T,String> stableId,
                              int maxRows, int maxPages) {
        Objects.requireNonNull(expected); Objects.requireNonNull(input); Objects.requireNonNull(stableId);
        if(maxRows<0||maxRows>100000||maxPages<1||maxPages>10000)
            throw new IllegalArgumentException("Invalid export bounds");
        try {
            if(!expected.equals(input.head()))return refuse(State.STALE);
            var rows=new ArrayList<T>();
            var ids=new HashSet<String>();
            var cursors=new HashSet<C>();
            C cursor=null;
            for(int n=0;n<maxPages;n++){
                var page=input.page(cursor);
                if(page==null||page.rows()==null)return refuse(State.UNAVAILABLE);
                if(!expected.equals(page.cut()))return refuse(State.STALE);
                if(page.rows().size()>maxRows-rows.size())return refuse(State.BUDGET);
                for(T row:page.rows()){
                    String id=stableId.apply(row);
                    if(id==null||id.isBlank())return refuse(State.UNAVAILABLE);
                    if(!ids.add(id))return refuse(State.DUPLICATE);
                    rows.add(row);
                }
                cursor=page.next();
                if(cursor==null){
                    if(!expected.equals(input.head()))return refuse(State.STALE);
                    return new Read<>(State.COMPLETE,rows);
                }
                if(!cursors.add(cursor))return refuse(State.DUPLICATE);
            }
            return refuse(State.BUDGET);
        }catch(IOException|RuntimeException invalid){
            return refuse(State.UNAVAILABLE);
        }
    }
}
