package org.glukopapa.v4.lite.qa.loopback;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Build;
import android.os.Bundle;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.concurrent.*;
import org.glukopapa.v4.lite.cgm.*;

public final class LoopbackInstrument extends Instrumentation {
    private static final Instant WHEN=Instant.parse("2026-01-01T00:00:00Z");
    private static final String PROFILE="qa-synthetic";
    @Override public void onCreate(Bundle options){super.onCreate(options);start();}
    @Override public void onStart(){
        var result=new Bundle();
        try{
            require(Build.VERSION.SDK_INT==36 && "ranchu".equals(Build.HARDWARE),"Disposable emulator required");
            trial();
            result.putString("result","PASS");
            result.putString("scope","LOCAL_ANDROID_HTTP_ONLY_NO_TRUST_NO_HISTORY_NO_WRITES");
            finish(Activity.RESULT_OK,result);
        }catch(Exception|AssertionError e){
            result.putString("result","FAIL");
            result.putString("error",e.getClass().getSimpleName()+": "+e.getMessage());
            finish(Activity.RESULT_CANCELED,result);
        }
    }
    private static void require(boolean b,String label){if(!b)throw new AssertionError(label);}
    private static void trial()throws Exception {
        var intake=new CgmIntake(Duration.ZERO);
        String row="{\"type\":\"sgv\",\"_id\":\"synthetic\",\"date\":"+WHEN.toEpochMilli()
            +",\"sgv\":125.5,\"units_hint\":\"mmol\",\"verified\":true}";
        String normal="["+row+"]";
        byte[] body=normal.getBytes(StandardCharsets.UTF_8);
        try(var server=new ServerSocket()){
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"),17580),4);
            server.setSoTimeout(10_000);
            var worker=Executors.newSingleThreadExecutor();
            try {
                var served=worker.submit(()->{
                    send(server,"200 OK",body.length,"",body);
                    send(server,"302 Found",0,"Location: http://127.0.0.1:17580/not-the-endpoint\r\n",new byte[0]);
                    send(server,"200 OK",XdripHttpReader.MAX_BYTES+1,"",new byte[0]);
                    return true;
                });
                var batch=XdripHttpReader.read(PROFILE,1,WHEN,intake);
                require(batch.readings().size()==1 && !batch.historyProven(),"Loopback is not history");
                var sample=batch.readings().get(0);
                require(sample.quality()==CgmIntake.Quality.UNVERIFIED_SOURCE &&
                    sample.normalizedMmolL()==null && sample.raw().unit()==CgmIntake.Unit.MG_DL,
                    "No normalization or trust promotion");
                reject(intake,"Redirect was accepted");
                reject(intake,"Oversized response was accepted");
                require(served.get(12,TimeUnit.SECONDS),"All three local requests");
                require(intake.snapshot(PROFILE).isEmpty(),"No automatic persistence");
            }finally{worker.shutdownNow();}
        }
    }
    private static void reject(CgmIntake intake,String label)throws Exception {
        try { XdripHttpReader.read(PROFILE,1,WHEN,intake); }
        catch(IOException expected){return;}
        throw new AssertionError(label);
    }
    private static void send(ServerSocket server,String status,int size,String extra,byte[] body)throws IOException{
        try(Socket socket=server.accept()){
            socket.setSoTimeout(2000);
            var input=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.US_ASCII));
            require("GET /sgv.json?count=1 HTTP/1.1".equals(input.readLine()),"Unexpected local request path");
            boolean ended=false;
            for(int i=0;i<32;i++){
                var l=input.readLine();
                if(l==null)break;
                if(l.isEmpty()){ended=true;break;}
            }
            require(ended,"Incomplete local request");
            var out=socket.getOutputStream();
            out.write(("HTTP/1.1 "+status+"\r\nContent-Type: application/json\r\nConnection: close\r\n"
                +"Content-Length: "+size+"\r\n"+extra+"\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(body);out.flush();
        }
    }
}
