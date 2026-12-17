package org.glukopapa.v4.lite.working;

/** Process-local publication fence. No I/O under this monitor. */
final class OwnerContextRestoreFence {
    private static Object generation=new Object();
    private static int restoring;
    private OwnerContextRestoreFence(){}
    static synchronized Object capture(){return restoring==0?generation:null;}
    static synchronized boolean publish(Object token,Runnable render){
        if(token==null||restoring!=0||token!=generation)return false;
        render.run();
        return true;
    }
    static synchronized Lease begin(){
        generation=new Object();
        restoring++;
        return new Lease();
    }
    static final class Lease implements AutoCloseable {
        private boolean closed;
        private Lease(){}
        @Override public void close(){
            synchronized(OwnerContextRestoreFence.class){
                if(closed)return;
                closed=true;
                restoring--;
            }
        }
    }
}
