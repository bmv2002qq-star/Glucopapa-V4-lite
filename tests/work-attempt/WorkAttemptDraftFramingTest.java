import java.util.Arrays;
import java.util.HexFormat;
import org.glukopapa.v4.lite.attempt.WorkAttemptDraftFraming;

public final class WorkAttemptDraftFramingTest {
    private static final String OWNER="local-owner", KIND="INJECTION", AT="2026-12-08T07:30:00Z";
    // Vectors generated independently using unsigned BE lengths, Java MUTF-8 code-unit rules and SHA-256.
    private static final String VECTOR="0b93c3443fd5a60210a0bd5e8a22fb60b44ca363daf5638ad9b4d2b36b38dc36";

    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static String digest(String owner,String kind,String time,byte[] payload)throws Exception {
        return WorkAttemptDraftFraming.digest(owner,kind,time,payload);
    }
    public static void main(String[] args)throws Exception {
        var payload=HexFormat.of().parseHex("0001027f80feff");
        var original=payload.clone();
        check(VECTOR.equals(digest(OWNER,KIND,AT,payload)),"Exact GP4:DRAFT:2 digest");
        check(Arrays.equals(original,payload),"No byte changes");
        String exotic=Character.toString(0x430)+(char)0+Character.toString(0x1f600);
        check("f8d4aed7dd19cfa32239f6051691bf7534e92baf8b7fd19cdc4d6785529796c4".equals(
            digest(exotic,"MEAL","2026-12-08T07:30:00.123456789Z",new byte[0])),
            "UTF NUL and surrogate units preserve existing framing");
        check(!VECTOR.equals(digest("other-owner",KIND,AT,payload)),"Profile sensitivity");
        check(!VECTOR.equals(digest(OWNER,"MEAL",AT,payload)),"Kind sensitivity");
        check(!VECTOR.equals(digest(OWNER,KIND,"2026-12-08T07:30:01Z",payload)),"Time sensitivity");
        check(!VECTOR.equals(digest(OWNER,KIND,AT,Arrays.copyOf(payload,payload.length+1))),"Payload length sensitivity");
        payload[4]^=1;
        check(!VECTOR.equals(digest(OWNER,KIND,AT,payload)),"Byte sensitivity");
        check(!digest("ab","c",AT,original).equals(digest("a","bc",AT,original)),"String boundary separation");
        System.out.println("PASS GP4:DRAFT:2 known vectors, immutable payload and input sensitivity");
    }
}
