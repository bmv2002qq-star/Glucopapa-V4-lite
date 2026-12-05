import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.glukopapa.v4.lite.recording.IntentStore;
import org.glukopapa.v4.lite.contract.FactIntent.*;
public final class IntentStoreTest {
    static final Key K=new Key("synthetic","M03","request",0);
    static final Instant T=Instant.parse("2026-01-01T00:00:00Z");
    static final String D="a".repeat(64);
    static int count;
    interface Action{void run()throws Exception;}
    static void check(boolean b,String name){if(!b)throw new AssertionError(name);count++;}
    static void reject(Action r,Class<? extends Exception> type)throws Exception {
        try{r.run();}catch(Exception e){if(type.isInstance(e)){count++;return;}throw e;}
        throw new AssertionError("Expected "+type.getName());
    }
    static void worker(Path root)throws Exception {
        IntentStore s=new IntentStore(root);
        Intent i=s.get(K);
        try{
            s.begin(i,0);
            System.out.println("CLAIMED");
        }catch(IllegalStateException e){System.out.println("REFUSED");}
    }
    static Process workerProcess(Path root)throws Exception {
        return new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),
            "-cp",System.getProperty("java.class.path"),"IntentStoreTest","worker",root.toString())
            .redirectErrorStream(true).start();
    }
    public static void main(String[] args)throws Exception{
        if(args.length>0){worker(Path.of(args[1]));return;}
        Path root=Files.createTempDirectory("gp4-synthetic-intent-");
        try{
            var s=new IntentStore(root);
            check(s.get(K)==null,"initial");
            var d=s.create(K,Kind.INJECTION,D,T);
            check(d.equals(new IntentStore(root).get(K)),"draft persisted");
            check(s.create(K,Kind.INJECTION,D,T).equals(d),"same draft");
            reject(()->s.create(K,Kind.INJECTION,"b".repeat(64),T),IllegalStateException.class);
            var confirmed=s.confirm(d,T);
            reject(()->s.confirm(d,T),IllegalStateException.class);
            check(new IntentStore(root).get(K).equals(confirmed),"confirmed durable");
            var p=workerProcess(root);var q=workerProcess(root);
            check(p.waitFor(20,java.util.concurrent.TimeUnit.SECONDS)&&q.waitFor(20,java.util.concurrent.TimeUnit.SECONDS),"workers complete");
            String a=new String(p.getInputStream().readAllBytes()).trim(),b=new String(q.getInputStream().readAllBytes()).trim();
            check(p.exitValue()==0&&q.exitValue()==0&&((a.equals("CLAIMED")&&b.equals("REFUSED"))||(b.equals("CLAIMED")&&a.equals("REFUSED"))),"one claimant "+a+" / "+b);
            var pending=new IntentStore(root).get(K);
            check(pending.phase()==Phase.SUBMISSION_STARTED&&pending.digest().equals(confirmed.digest()),"one durable claim");
            var recovered=new IntentStore(root).recover(K);
            check(recovered.phase()==Phase.UNKNOWN_OUTCOME&&recovered.key().equals(K),"restart lookup only");
            reject(()->s.begin(recovered,0),IllegalStateException.class);
            var wrong=new Receipt(K,"b".repeat(64),Outcome.COMMITTED,"synthetic-f",1L);
            check(s.resolve(recovered,wrong,0).equals(recovered),"wrong digest");
            var right=new Receipt(K,recovered.digest(),Outcome.COMMITTED,"synthetic-f",1L);
            check(s.resolve(recovered,right,1).equals(recovered),"wrong epoch");
            var done=s.resolve(recovered,right,0);
            check(done.phase()==Phase.RECORDED&&new IntentStore(root).recover(K).equals(done),"receipt durable");
            reject(()->s.create(K,Kind.INJECTION,D,T),IllegalStateException.class);
            var other=new Key("synthetic-other","M03","request",0);
            check(s.get(other)==null,"profile scoped");
            var otherOwner=new Key("synthetic","M02","request",0);
            check(s.get(otherOwner)==null,"owner scoped");
            var k2=new Key("synthetic","M02","draft",0);
            var c=s.cancel(s.create(k2,Kind.MEAL,D,T));
            check(c.phase()==Phase.CANCELLED&&s.recover(k2).equals(c),"cancel durable");
            var k3=new Key("synthetic","M03","confirmed",0);
            s.confirm(s.create(k3,Kind.INJECTION,D,T),T);
            check(new IntentStore(root).recover(k3).phase()==Phase.UNKNOWN_OUTCOME,"confirmed recovery");
            try(var files=Files.list(root)){
                for(Path file:files.filter(x->x.toString().endsWith(".intent")).toList())
                    Files.write(file,new byte[]{0,1,2},StandardOpenOption.TRUNCATE_EXISTING);
            }
            reject(()->s.get(K),java.io.IOException.class);
            reject(()->s.create(K,Kind.INJECTION,D,T),java.io.IOException.class);
            try(var files=Files.list(root)){check(files.noneMatch(x->x.toString().endsWith(".tmp")),"no temp leftovers");}
            System.out.println("PASS IntentStore "+count+"/"+count);
        }finally{
            try(var files=Files.walk(root)){for(Path path:files.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);}
        }
    }
}
