package org.glukopapa.v4.lite.working;
import java.io.*;
import java.nio.ByteBuffer;
import java.security.PublicKey;
import java.security.KeyFactory;
import java.security.spec.X509EncodedKeySpec;
import android.content.Context;
import android.util.AtomicFile;

final class PlanSummaryStore {
    static final int SIZE=Program.BODY+Program.SIG, STORE=0x47505371;
    static final Object LOCK=new Object();
    private PlanSummaryStore(){}
    static AtomicFile open(Context c){return new AtomicFile(new File(c.getNoBackupFilesDir(),"plan-summary-module-preview"));}
    static PublicKey key(Context c)throws Exception{
        if(WorkPlanSummaryPin.SHA.isEmpty())throw new IOException("Plan summary key not configured");
        try(var input=c.getAssets().open("plan-summary-owner.der")){
            var pub=input.readNBytes(1024);
            if(pub.length==0||pub.length>=1024)throw new IOException("Invalid plan summary key");
            String actual=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(pub));
            if(!WorkPlanSummaryPin.SHA.equals(actual))throw new IOException("Plan summary key fingerprint mismatch");
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(pub));
        }
    }
    static State load(AtomicFile file,PublicKey signer)throws IOException{
        try(var in=file.openRead()){
            var data=in.readNBytes(13+2*SIZE);
            if(data.length>12+2*SIZE)throw new IOException("State too large");
            return State.decode(data,signer);
        }catch(FileNotFoundException e){
            if(file.getBaseFile().exists()||new File(file.getBaseFile().getPath()+".bak").exists())throw e;
            return State.empty();
        }
    }
    static void save(AtomicFile file,PublicKey signer,State state)throws IOException{
        byte[] data=state.encode();FileOutputStream out=file.startWrite();
        try{out.write(data);out.getFD().sync();file.finishWrite(out);out=null;}
        finally{if(out!=null)file.failWrite(out);}
        if(!java.util.Arrays.equals(data,load(file,signer).encode()))throw new IOException("Readback failed");
    }
    record Evaluation(long epoch,long revision,Program.Result result,boolean absent) {}
    static Evaluation evaluate(android.app.Activity c,PrivateMealPlan.Snapshot shown){
        long epoch=CoreMealWorkflowActivity.activeEpoch(c);
        if(epoch<0)return null;
        synchronized(LOCK){
            try(var draft=new PrivateMealPlan(c,WorkingOwnerState.PROFILE)){
                if(!draft.load().equals(shown))return null;
                if(shown.rows().stream().anyMatch(row->row.direct()!=null))return null;
                var active=load(open(c),key(c)).active;
                var units=shown.rows().stream().map(item->item.unit()==org.glukopapa.v4.lite.plate.PortionLedger.Unit.G
                    ?Program.Unit.GRAMS:Program.Unit.MILLILITRES).toList();
                var value=active==null?null:active.run(new Program.PlanFrame(epoch,shown.revision(),units));
                if(!draft.load().equals(shown)||CoreMealWorkflowActivity.activeEpoch(c)!=epoch)return null;
                return new Evaluation(epoch,shown.revision(),value,active==null);
            }catch(Exception invalid){return null;}
        }
    }
    static String displayIfCurrent(android.app.Activity c,PrivateMealPlan.Snapshot target,Evaluation value){
        if(value==null||value.revision()!=target.revision())return "Сводка плана недоступна.";
        synchronized(LOCK){
            try(var draft=new PrivateMealPlan(c,WorkingOwnerState.PROFILE)){
                if(value.epoch()!=CoreMealWorkflowActivity.activeEpoch(c)||!draft.load().equals(target))
                    return "Сводка плана недоступна.";
                var active=load(open(c),key(c)).active;
                if(active==null&&value.absent())return "Сводка плана: модуль не установлен.";
                return active!=null&&value.result()!=null&&active.current(value.result().stamp(),value.epoch(),value.revision())
                    ?value.result().label():"Сводка плана недоступна.";
            }catch(Exception invalid){return "Сводка плана недоступна.";}
        }
    }
    static final class State {
        final int floor;
        final Program active, previous;
        private State(int floor, Program active, Program previous) { this.floor=floor; this.active=active; this.previous=previous; }
        static State empty() { return new State(0,null,null); }
        State update(Program next) throws IOException {
            if (next.version <= floor) throw new IOException("Version is not newer");
            return new State(next.version,next,active);
        }
        State rollback() throws IOException {
            if (previous == null) throw new IOException("No verified previous version");
            return new State(floor,previous,null);
        }
        byte[] encode() {
            int count=(active==null?0:1)+(previous==null?0:1);
            ByteBuffer b=ByteBuffer.allocate(12+count*SIZE);
            b.putInt(STORE).putInt(floor).putInt(count);
            if (active!=null) b.put(active.signedBytes());
            if (previous!=null) b.put(previous.signedBytes());
            return b.array();
        }
        static State decode(byte[] bytes, PublicKey key) throws IOException {
            if (bytes.length<12 || bytes.length>12+2*SIZE) throw new IOException("Invalid snapshot size");
            ByteBuffer b=ByteBuffer.wrap(bytes);
            if (b.getInt()!=STORE) throw new IOException("Unknown state");
            int floor=b.getInt(), count=b.getInt();
            if (count<0 || count>2 || bytes.length!=12+count*SIZE || (count==0 ? floor!=0 : floor<1))
                throw new IOException("Invalid snapshot");
            Program active=null, previous=null;
            if (count>0) { byte[] raw=new byte[SIZE]; b.get(raw); active=Program.verify(raw,key); }
            if (count>1) { byte[] raw=new byte[SIZE]; b.get(raw); previous=Program.verify(raw,key); }
            if (active!=null && active.version>floor || previous!=null &&
                (active==null || previous.version>=active.version || active.version!=floor))
                throw new IOException("Incoherent state");
            return new State(floor,active,previous);
        }
    }

}
