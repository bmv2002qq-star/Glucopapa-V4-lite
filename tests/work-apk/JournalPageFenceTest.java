package org.glukopapa.v4.lite.m01;

import java.util.Arrays;
import java.util.List;
import static org.glukopapa.v4.lite.m01.JournalPageFence.Decision.*;

public final class JournalPageFenceTest {
    static void expect(Object expected,Object actual){
        if(!expected.equals(actual))throw new AssertionError("expected "+expected+", got "+actual);
    }

    public static void main(String[] args){
        var fence=new JournalPageFence(4,8);
        expect(ACCEPT,fence.append(List.of("old","a"),"first"));
        expect(INVALID,fence.append(List.of("new","old"),"second")); // the earlier ID need not be visible
        expect(INVALID,fence.append(List.of("new","new"),"second"));
        expect(INVALID,fence.append(Arrays.asList("new",null),"second"));
        expect(ACCEPT,fence.append(List.of("new"),"second")); // no partially accepted ID from rejected pages
        expect(INVALID,fence.append(List.of("later"),"first")); // nonconsecutive cursor cycle
        expect(ACCEPT,fence.append(List.of("later"),"third"));
        expect(true,fence.exhausted("third"));
        expect(LIMIT,fence.append(List.of("too-much"),null));
        expect(INVALID,fence.append(List.of(),null));
        fence.reset();
        expect(ACCEPT,fence.append(List.of(),"first"));
        expect(INVALID,fence.append(List.of(),"first"));
        expect(ACCEPT,fence.append(List.of("old"),null));
        expect(false,fence.exhausted(null));
        expect(INVALID,fence.append(List.of("after-end"),null));
        var sparse=new JournalPageFence(3000,3);
        expect(ACCEPT,sparse.append(List.of(),"first"));
        expect(false,sparse.exhausted("first"));
        expect(ACCEPT,sparse.append(List.of("one"),"second"));
        expect(INVALID,sparse.append(List.of(),"first"));
        expect(INVALID,sparse.append(List.of("one"),"fresh"));
        expect(ACCEPT,sparse.append(List.of(),"third"));
        expect(true,sparse.exhausted("third"));
        expect(LIMIT,sparse.append(List.of("two"),null));
        expect(INVALID,sparse.append(List.of(),null));
        sparse.reset();
        expect(ACCEPT,sparse.append(List.of(),"first"));
        expect(ACCEPT,sparse.append(List.of(),"second"));
        expect(ACCEPT,sparse.append(List.of("two"),null));
        expect(false,sparse.exhausted(null));
        expect(INVALID,sparse.append(List.of(),null));
        System.out.println("PASS 29 assertions: sparse pagination, cursor cycles, duplicate IDs, atomic rejection, separate limits and reset");
    }
}
