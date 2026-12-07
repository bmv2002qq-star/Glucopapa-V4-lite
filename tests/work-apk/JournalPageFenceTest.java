package org.glukopapa.v4.lite.m01;

import java.util.Arrays;
import java.util.List;
import static org.glukopapa.v4.lite.m01.JournalPageFence.Decision.*;

public final class JournalPageFenceTest {
    static void expect(Object expected,Object actual){
        if(!expected.equals(actual))throw new AssertionError("expected "+expected+", got "+actual);
    }

    public static void main(String[] args){
        var fence=new JournalPageFence(4);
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
        expect(INVALID,fence.append(List.of(),"first"));
        expect(ACCEPT,fence.append(List.of("old"),null));
        expect(false,fence.exhausted(null));
        expect(INVALID,fence.append(List.of("after-end"),null));
        System.out.println("PASS 14 assertions: repeats, cursor cycles, atomic rejection, limit, empty and reset");
    }
}
