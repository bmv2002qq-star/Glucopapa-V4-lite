package org.glukopapa.v4.lite.cgm;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.time.Instant;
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
    private static XdripSgvAdapter.Batch read(String profile,int count,Instant received,CgmIntake intake,
                                              boolean legacyLatest)throws IOException{
        if(count<1||count>1000)throw new IllegalArgumentException("Count limit");
        Objects.requireNonNull(received);Objects.requireNonNull(intake);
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
            return legacyLatest ? XdripSgvAdapter.decodeLatestV2(profile,rows,received,intake)
                                : XdripSgvAdapter.decode(profile,rows,received,intake);
        }catch(IllegalArgumentException|ArithmeticException e){throw new IOException("Invalid local SGV response",e);}
        finally{c.disconnect();}
    }
}
