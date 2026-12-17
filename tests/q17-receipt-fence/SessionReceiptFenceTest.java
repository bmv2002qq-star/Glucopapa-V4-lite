package org.glukopapa.v4.lite.working;

import java.util.UUID;
import org.glukopapa.v4.lite.working.SessionReceiptFence.*;

final class SessionReceiptFenceTest {
    private static UUID id(int n) { return new UUID(0, n); }
    private static void require(boolean condition) { if (!condition) throw new AssertionError(); }
    public static void main(String[] args) {
        Operation pinned = new Operation(id(1), "synthetic", 4, Role.MEAL, id(2));
        Receipt canonical = new Receipt(id(3), 8, "a".repeat(64));
        Receipt other = new Receipt(id(4), 9, "b".repeat(64));
        int[] lookups = {0};
        CommittedReader reader = (profile, epoch, role, request) -> {
            require(profile.equals("synthetic") && epoch == 4 && role == Role.MEAL && request.equals(id(2)));
            lookups[0]++;
            return canonical;
        };
        require(SessionReceiptFence.attribute(pinned,id(1),"synthetic",4,other,reader) == null);
        require(SessionReceiptFence.attribute(pinned,id(1),"synthetic",4,new Receipt(id(3),9,"a".repeat(64)),reader) == null);
        require(SessionReceiptFence.attribute(pinned,id(1),"synthetic",4,new Receipt(id(3),8,"b".repeat(64)),reader) == null);
        require(SessionReceiptFence.attribute(pinned,id(1),"synthetic",4,canonical,reader) == canonical);
        require(SessionReceiptFence.attribute(pinned,id(1),"synthetic",4,canonical,reader) == canonical);
        require(SessionReceiptFence.attribute(pinned,id(5),"synthetic",4,canonical,reader) == null);
        require(SessionReceiptFence.attribute(pinned,id(1),"other",4,canonical,reader) == null);
        require(SessionReceiptFence.attribute(pinned,id(1),"synthetic",5,canonical,reader) == null);
        require(SessionReceiptFence.attribute(pinned,id(1),"synthetic",4,null,reader) == null);
        require(lookups[0] == 5);
        require(SessionReceiptFence.attribute(pinned,id(1),"synthetic",4,canonical,(a,b,c,d)->null) == null);
        System.out.println("PASS Q17 receipt identity: wrong committed receipt, revision and digest rejected; scope and no-result fail closed");
    }
}
