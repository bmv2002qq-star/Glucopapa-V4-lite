package org.glukopapa.v4.lite.recording;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import org.glukopapa.v4.lite.contract.FactIntent;
import org.glukopapa.v4.lite.contract.FactIntent.*;

/** Metadata-only private intent journal; no network, physical actions or automatic resubmission.
 * Root must be an already established private directory. Android filesystem behavior requires device tests.
 */
public final class IntentStore {
    private static final int MAGIC=0x47503449, FORMAT=1, MAX_BYTES=16384;
    private final Path root;
    public IntentStore(Path privateRoot)throws IOException {
        root=privateRoot.toRealPath(LinkOption.NOFOLLOW_LINKS);
        if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))throw new IOException("Private root required");
    }
    private static byte[] sha(byte[] data) {
        try{return MessageDigest.getInstance("SHA-256").digest(data);}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static void key(DataOutputStream d,Key k)throws IOException {
        d.writeUTF(k.profile());d.writeUTF(k.owner());d.writeUTF(k.requestId());d.writeLong(k.epoch());
    }
    private static Key key(DataInputStream d)throws IOException {
        return new Key(d.readUTF(),d.readUTF(),d.readUTF(),d.readLong());
    }
    private Path slot(Key k)throws IOException {
        var b=new ByteArrayOutputStream();
        try(var d=new DataOutputStream(b)){key(d,k);}
        return root.resolve(HexFormat.of().formatHex(sha(b.toByteArray()))+".intent");
    }
    private static void optional(DataOutputStream d,String v)throws IOException {
        d.writeBoolean(v!=null);if(v!=null)d.writeUTF(v);
    }
    private static String optional(DataInputStream d)throws IOException {return d.readBoolean()?d.readUTF():null;}
    private static byte[] encode(Intent i)throws IOException {
        var b=new ByteArrayOutputStream();
        try(var d=new DataOutputStream(b)){
            d.writeInt(MAGIC);d.writeInt(FORMAT);key(d,i.key());
            d.writeUTF(i.kind().name());d.writeUTF(i.digest());d.writeUTF(i.occurredAt().toString());
            optional(d,i.confirmedAt()==null?null:i.confirmedAt().toString());
            d.writeUTF(i.phase().name());optional(d,i.recordedFactId());
            d.writeBoolean(i.recordVersion()!=null);
            if(i.recordVersion()!=null)d.writeLong(i.recordVersion());
        }
        byte[] body=b.toByteArray();
        if(body.length+32>MAX_BYTES)throw new IOException("Intent too large");
        var out=new ByteArrayOutputStream();
        out.write(body);out.write(sha(body));return out.toByteArray();
    }
    private Intent read(Key expected)throws IOException {
        Path path=slot(expected);
        byte[] all;
        try(var in=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){
            all=in.readNBytes(MAX_BYTES+1);
        }catch(NoSuchFileException e){return null;}
        if(all.length<40||all.length>MAX_BYTES)throw new IOException("Invalid intent length");
        byte[] body=java.util.Arrays.copyOf(all,all.length-32);
        byte[] checksum=java.util.Arrays.copyOfRange(all,all.length-32,all.length);
        if(!MessageDigest.isEqual(checksum,sha(body)))throw new IOException("Intent checksum mismatch");
        try(var d=new DataInputStream(new ByteArrayInputStream(body))){
            if(d.readInt()!=MAGIC||d.readInt()!=FORMAT)throw new IOException("Unknown format");
            Key actual=key(d);
            if(!actual.equals(expected))throw new IOException("Wrong intent key");
            Kind kind=Kind.valueOf(d.readUTF());
            String digest=d.readUTF();Instant occurred=Instant.parse(d.readUTF());
            String confirmed=optional(d);Phase phase=Phase.valueOf(d.readUTF());
            String fact=optional(d);Long version=d.readBoolean()?d.readLong():null;
            if(d.read()!=-1)throw new IOException("Trailing intent data");
            return new Intent(actual,kind,digest,occurred,confirmed==null?null:Instant.parse(confirmed),phase,fact,version);
        }catch(RuntimeException e){throw new IOException("Invalid intent record",e);}
    }
    /** Fail closed if the filesystem cannot provide atomic replacement or directory fsync.
     * A thrown exception is not proof that a write did not occur; reopen and reconcile.
     */
    private void persist(Intent i)throws IOException {
        Path path=slot(i.key()),temp=Files.createTempFile(root,"intent-",".tmp");
        try {
            byte[] bytes=encode(i);
            try(var ch=FileChannel.open(temp,StandardOpenOption.WRITE,StandardOpenOption.TRUNCATE_EXISTING)){
                ByteBuffer b=ByteBuffer.wrap(bytes);
                while(b.hasRemaining())ch.write(b);
                ch.force(true);
            }
            Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            try(var dir=FileChannel.open(root,StandardOpenOption.READ)){dir.force(true);}
        }finally{Files.deleteIfExists(temp);}
    }
    private interface Action<T>{T run()throws IOException;}
    private synchronized <T> T locked(Action<T> action)throws IOException {
        try(FileChannel ch=FileChannel.open(root.resolve(".intent.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
            FileLock ignored=ch.lock()) {return action.run();}
        catch(java.nio.channels.OverlappingFileLockException e){throw new IOException("Concurrent store access",e);}
    }
    public Intent get(Key k)throws IOException {return locked(()->read(k));}
    public Intent create(Key k,Kind kind,String digest,Instant occurred)throws IOException {
        Intent wanted=FactIntent.draft(k,kind,digest,occurred);
        return locked(()->{
            Intent prior=read(k);
            if(prior!=null){
                if(!prior.equals(wanted))throw new IllegalStateException("Intent ID already used");
                return prior;
            }
            persist(wanted);return wanted;
        });
    }
    private interface Transition{Intent apply(Intent i);}
    private Intent transition(Intent expected,Transition f)throws IOException {
        Objects.requireNonNull(expected);
        return locked(()->{
            Intent actual=read(expected.key());
            if(!expected.equals(actual))throw new IllegalStateException("Stale intent");
            Intent next=f.apply(actual);
            if(!next.key().equals(actual.key()))throw new IllegalStateException("Changed key");
            if(!next.equals(actual))persist(next);
            return next;
        });
    }
    public Intent confirm(Intent expected,Instant at)throws IOException {
        return transition(expected,i->FactIntent.confirmExistingFact(i,at));
    }
    public Intent cancel(Intent expected)throws IOException {
        return transition(expected,FactIntent::cancelDraft);
    }
    public Intent begin(Intent expected,long epoch)throws IOException {
        return transition(expected,i->FactIntent.beginSubmission(i,epoch));
    }
    public Intent recover(Key k)throws IOException {
        return locked(()->{
            Intent actual=read(k);
            if(actual==null)return null;
            Intent next=FactIntent.recover(actual);
            if(!next.equals(actual))persist(next);
            return next;
        });
    }
    public Intent resolve(Intent expected,Receipt receipt,long epoch)throws IOException {
        return transition(expected,i->FactIntent.resolve(i,receipt,epoch));
    }
}
