package org.glukopapa.v4.lite.cgm;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.time.Instant;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Read-only loopback transport. Does not authenticate a source or schedule polling. */
public final class XdripHttpReader {
    public static final int MAX_BYTES=262144;
    private XdripHttpReader(){}
    public static XdripSgvAdapter.Batch read(String profile,int count,Instant received,CgmIntake intake)throws IOException{
        return read(profile,count,received,intake,false);
    }
    /** V2 live path: one web row, independent of the Android ContentProvider. */
    public static XdripSgvAdapter.Batch readLatestV2(String profile,Instant received,CgmIntake intake)throws IOException{
        return read(profile,1,received,intake,true);
    }
    /** Timestamp this live read at receipt, not at the start of the HTTP request. */
    public static XdripSgvAdapter.Batch readLatestV2(String profile,Clock clock,CgmIntake intake)throws IOException{
        Objects.requireNonNull(clock);Objects.requireNonNull(intake);
        Instant started=clock.instant();
        var rows=fetchRows(1);
        Instant received=clock.instant();
        if(received.isBefore(started))throw new IOException("Clock moved backwards during local SGV fetch");
        try{
            return XdripSgvAdapter.decodeLatestV2(profile,rows,received,intake);
        }catch(IllegalArgumentException|ArithmeticException e){
            throw new IOException("Invalid local SGV response",e);
        }
    }
    private static XdripSgvAdapter.Batch read(String profile,int count,Instant received,CgmIntake intake,
                                              boolean legacyLatest)throws IOException{
        Objects.requireNonNull(received);Objects.requireNonNull(intake);
        var rows=fetchRows(count);
        try{
            return legacyLatest ? XdripSgvAdapter.decodeLatestV2(profile,rows,received,intake)
                                : XdripSgvAdapter.decode(profile,rows,received,intake);
        }catch(IllegalArgumentException|ArithmeticException e){throw new IOException("Invalid local SGV response",e);}
    }
    /** V2 retrospective request, kept separate from current polling and persistence. */
    public static XdripSgvAdapter.HistoryReview readHistoryV2(String profile,XdripSgvAdapter.HistoryAnchor anchor,
                                                              Clock clock,CgmIntake intake)throws IOException{
        Objects.requireNonNull(clock);Objects.requireNonNull(intake);
        var started=clock.instant();
        if(!XdripSgvAdapter.validHistoryAnchor(anchor,started))
            return XdripSgvAdapter.HistoryReview.refuse(XdripSgvAdapter.HistoryState.NEEDS_ANCHOR);
        var rows=fetchRows(XdripSgvAdapter.V2_HISTORY_COUNT);
        var finished=clock.instant();
        if(finished.isBefore(started))
            return XdripSgvAdapter.HistoryReview.refuse(XdripSgvAdapter.HistoryState.NEEDS_ANCHOR);
        return XdripSgvAdapter.reviewHistoryV2(profile,rows,anchor,finished,intake);
    }
    private static List<Map<String,?>> fetchRows(int count)throws IOException{
        if(count<1||count>1000)throw new IllegalArgumentException("Count limit");
        URL endpoint=URI.create(XdripSgvAdapter.LOCAL_ENDPOINT+"?count="+count).toURL();
        HttpURLConnection c=(HttpURLConnection)endpoint.openConnection(Proxy.NO_PROXY);
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(2000);c.setReadTimeout(2000);
        c.setRequestMethod("GET");c.setUseCaches(false);
        c.setRequestProperty("Accept","application/json");c.setRequestProperty("Accept-Encoding","identity");
        long start=System.nanoTime();
        try{
            if(c.getResponseCode()!=200)throw new IOException("Local SGV HTTP status");
            long declared=c.getContentLengthLong();
            if(declared>MAX_BYTES)throw new IOException("SGV response limit");
            String encoding=c.getContentEncoding();
            if(encoding!=null&&!"identity".equalsIgnoreCase(encoding))throw new IOException("Unexpected encoding");
            byte[] bytes;
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buffer=new byte[8192];int n;
                while((n=in.read(buffer))!=-1){
                    if(System.nanoTime()-start>5_000_000_000L||out.size()+n>MAX_BYTES)throw new IOException("SGV time/size limit");
                    out.write(buffer,0,n);
                }
                bytes=out.toByteArray();
            }
            if(declared>=0&&declared!=bytes.length)throw new IOException("Incomplete SGV body");
            String json=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            var rows=SgvJson.rows(json);
            if(rows.size()>count)throw new IOException("Unexpected row count");
            return rows;
        }catch(IllegalArgumentException|ArithmeticException e){throw new IOException("Invalid local SGV response",e);}
        finally{c.disconnect();}
    }
}
