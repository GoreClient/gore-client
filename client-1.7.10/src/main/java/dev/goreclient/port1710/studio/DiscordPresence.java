package dev.goreclient.port1710.studio;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.AsynchronousFileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Fixed "Playing Gore Client" over Discord's local desktop RPC. Never opens Discord or uses auth. */
public final class DiscordPresence {
    // Publisher-owned Discord Developer Portal Application ID; app display name = Gore Client.
    // Public owner-supplied ID only. No runtime overrides or credentials.
    private static final String APP_ID="1582612913951346720";
    private static final boolean SUPPORTED=System.getProperty("os.name","").startsWith("Windows")
        && validId(APP_ID);
    private static final Object lock=new Object();
    private static volatile boolean enabled=true, playing, terminated;
    private static volatile Thread worker;
    private static volatile long generation;
    private static final long SECOND=1_000_000_000L;

    public static boolean supported(){return SUPPORTED;}
    public static void enabled(boolean value){if(enabled!=value){enabled=value;signal();}}
    public static void playing(boolean value){if(playing!=value){playing=value;signal();}}
    private static boolean wanted(){return SUPPORTED&&enabled&&playing&&!terminated;}
    private static void signal(){
        if(!SUPPORTED)return;
        synchronized(lock){
            generation++;
            if(wanted()&&worker==null){
                Thread thread=new Thread(DiscordPresence::run,"Gore Discord presence");
                thread.setDaemon(true);
                worker=thread;
                thread.start();
            }
            lock.notifyAll();
        }
    }
    public static void shutdown(){
        terminated=true;
        signal();
        Thread thread=worker;
        if(thread!=null&&thread!=Thread.currentThread()){
            try{thread.join(600);}catch(InterruptedException stop){Thread.currentThread().interrupt();}
        }
    }
    private static void waitForChange(long millis) throws InterruptedException{
        synchronized(lock){if(!terminated)lock.wait(millis);}
    }
    private static void run(){
        try{
            final int pid=((Number)Class.forName("java.lang.ProcessHandle").getMethod("pid").invoke(
                Class.forName("java.lang.ProcessHandle").getMethod("current").invoke(null))).intValue();
            if(pid<=0)return;
            while(!terminated){
                final long epoch;
                synchronized(lock){
                    while(!wanted()&&!terminated)lock.wait();
                    if(terminated)return;
                    epoch=generation;
                }
                try(Pipe pipe=Pipe.discord()){
                    if(pipe!=null&&wanted()&&generation==epoch)session(pipe,APP_ID,pid,()->wanted()&&generation==epoch);
                }catch(IOException|RuntimeException ignored){/* Discord absent, busy or refused; continue vanilla. */}
                long waitUntil=System.nanoTime()+5*SECOND;
                while(wanted()&&generation==epoch&&System.nanoTime()<waitUntil)waitForChange(350);
            }
        }catch(ReflectiveOperationException|LinkageError|SecurityException unavailable){
            // Unsupported runtime; no fallback protocol, account access or logging.
            terminated=true;
        }catch(InterruptedException stop){
            Thread.currentThread().interrupt();
        }finally{
            synchronized(lock){worker=null;}
        }
    }

    static boolean validId(String id){
        if(id==null||!id.matches("[1-9][0-9]{16,19}"))return false;
        try{return Long.parseUnsignedLong(id)!=0L;}catch(NumberFormatException invalid){return false;}
    }

    interface Wanted{boolean get();}
    static void session(Pipe pipe,String id,int pid,Wanted want) throws IOException, InterruptedException{
        pipe.send(0,("{\"v\":1,\"client_id\":\""+id+"\"}").getBytes(StandardCharsets.UTF_8));
        if(!await(pipe,null,want,3*SECOND)||!want.get())return;
        String nonce=UUID.randomUUID().toString();
        // Never duplicate the application name in fields, or include username,
        // server/address/world, timestamp, activity images/links, party or join data.
        try{
            pipe.send(1,activity(pid,nonce,true));
            if(!await(pipe,nonce,want,SECOND*3))return;
            while(want.get()){
                Frame msg=pipe.next(100);
                if(msg!=null&&msg.op==3)pipe.send(4,msg.body);
            }
        }finally{
            // Best-effort clear on the same session, even if ACK for SET was lost.
            // Discord also removes local activity associated with a closed connection.
            try{
                String clear=UUID.randomUUID().toString();
                pipe.send(1,activity(pid,clear,false));
                await(pipe,clear,()->true,TimeUnit.MILLISECONDS.toNanos(260));
            }catch(IOException ignored){/* Client no longer reachable. */}
        }
    }
    private static boolean await(Pipe pipe,String nonce,Wanted want,long duration) throws IOException, InterruptedException{
        long until=System.nanoTime()+duration;
        while(want.get()&&System.nanoTime()<until){
            Frame msg=pipe.next(80);
            if(msg==null)continue;
            if(msg.op==3){pipe.send(4,msg.body);continue;}
            if(msg.op!=1)throw new IOException("Unexpected RPC frame");
            Response response=Response.parse(msg.body);
            if(nonce==null&&"DISPATCH".equals(response.cmd)&&"READY".equals(response.evt))return true;
            if("ERROR".equals(response.evt)&&(nonce==null||nonce.equals(response.nonce)))return false;
            if(nonce!=null&&nonce.equals(response.nonce)&&"SET_ACTIVITY".equals(response.cmd)&&response.evt==null)return true;
        }
        return false;
    }
    static byte[] activity(int pid,String nonce,boolean show){
        return ("{\"cmd\":\"SET_ACTIVITY\",\"args\":{\"pid\":"+pid+",\"activity\":"
            +(show?"{\"type\":0}":"null")+"},\"nonce\":\""+nonce+"\"}").getBytes(StandardCharsets.UTF_8);
    }
    static final class Response{
        String cmd,evt,nonce;
        static Response parse(byte[] json) throws IOException{
            Response out=new Response();
            try(JsonReader r=new JsonReader(new StringReader(new String(json,StandardCharsets.UTF_8)))){
                r.beginObject();
                while(r.hasNext()){
                    String key=r.nextName();
                    if("cmd".equals(key)||"evt".equals(key)||"nonce".equals(key)){
                        String value;
                        if(r.peek()==JsonToken.NULL){r.nextNull();value=null;}
                        else if(r.peek()==JsonToken.STRING)value=r.nextString();
                        else throw new IOException("Invalid RPC reply");
                        if("cmd".equals(key))out.cmd=value;
                        else if("evt".equals(key))out.evt=value;
                        else out.nonce=value;
                    }else r.skipValue(); // Do not retain READY account data.
                }
                r.endObject();
                if(r.peek()!=JsonToken.END_DOCUMENT)throw new IOException("Trailing RPC bytes");
            }catch(IllegalStateException invalid){throw new IOException("Invalid RPC reply");}
            return out;
        }
    }
    static final class Frame {
        final int op;
        final byte[] body;
        Frame(int opcode,byte[] bytes){op=opcode;body=bytes;}
    }
    static final class Pipe implements AutoCloseable {
        private static final int LIMIT=16384;
        private final AsynchronousFileChannel channel;
        private ByteBuffer header=ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
        private ByteBuffer payload;
        private Future<Integer> pending;
        private int op;
        private Pipe(AsynchronousFileChannel channel){this.channel=channel;}
        static Pipe open(String endpoint) throws IOException{
            return new Pipe(AsynchronousFileChannel.open(Paths.get(endpoint),StandardOpenOption.READ,StandardOpenOption.WRITE));
        }
        static Pipe discord(){
            for(int i=0;i<10;i++){
                if(!wanted())return null;
                try{return open("\\\\.\\pipe\\discord-ipc-"+i);}catch(IOException ignored){/* Next local index. */}
            }
            return null;
        }
        Frame next(int ms) throws IOException,InterruptedException{
            ByteBuffer buffer=payload==null?header:payload;
            if(pending!=null||buffer.hasRemaining()){
                if(pending==null)pending=channel.read(buffer,0);
                try{
                    if(pending.get(ms,TimeUnit.MILLISECONDS)<=0)throw new IOException("Closed RPC pipe");
                    pending=null;
                }catch(TimeoutException retry){return null;} // Still the same read; do not discard consumed bytes.
                catch(ExecutionException failure){throw new IOException("Invalid RPC read");}
                if(buffer.hasRemaining())return null;
            }
            if(payload==null){
                header.flip();op=header.getInt();int size=header.getInt();header.clear();
                if(op<1||op>4||size<0||size>LIMIT)throw new IOException("RPC header outside expected bounds");
                payload=ByteBuffer.allocate(size);
                if(size>0)return null;
            }
            Frame result=new Frame(op,payload.array());
            payload=null;
            if(result.op==2)throw new IOException("RPC closed");
            return result;
        }
        void send(int opcode,byte[] body) throws IOException,InterruptedException{
            if(body.length>LIMIT)throw new IOException("RPC message too large");
            ByteBuffer data=ByteBuffer.allocate(8+body.length).order(ByteOrder.LITTLE_ENDIAN);
            data.putInt(opcode).putInt(body.length).put(body).flip();
            long until=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(250);
            try{
                while(data.hasRemaining()){
                    long remaining=until-System.nanoTime();
                    if(remaining<=0||channel.write(data,0).get(remaining,TimeUnit.NANOSECONDS)<=0)
                        throw new IOException("RPC write timed out");
                }
            }catch(TimeoutException|ExecutionException failure){throw new IOException("RPC write failed");}
        }
        @Override public void close() throws IOException{channel.close();}
    }
    private DiscordPresence(){}
}
