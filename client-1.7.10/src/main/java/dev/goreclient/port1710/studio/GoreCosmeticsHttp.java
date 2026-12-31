package dev.goreclient.port1710.studio;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

/** Narrow HTTPS protocol. Never takes any Microsoft/Xbox/Mojang credential as input. */
final class GoreCosmeticsHttp {
    private static final String ORIGIN="https://jbsgwfvcvbrmnaqzavae.supabase.co/functions/v1/gore-cosmetics/v4/";

    private static final boolean PUBLIC=Boolean.getBoolean("gore.cosmetics.public");
    static boolean publicEnabled(){return PUBLIC;}
    static boolean available(){return PUBLIC||previewEnabled();}

    static final class Refused extends IOException {
        private static final long serialVersionUID=1L;
        final int code;
        Refused(int code){super("Cosmetics service refused");this.code=code;}
    }

    // Let the Worker finish its 4.5s verification timeout, D1 writes and return trip.
    static int readTimeout(String operation){return ("verify".equals(operation)||"claim".equals(operation))?9000:4500;}

    static boolean upstreamDenied(int code){return code>=583&&code<=586;}
    static String reason(String stage,int code){
        if(code==429)return stage+": rate limited. Retrying.";
        if(code==403)return stage+": refused (403). Retrying.";
        if(code==409)return stage+": stale or busy. Retrying.";
        if(code>=500&&code<600)return stage+": service error "+code+". Retrying.";
        if(code>=100&&code<500)return stage+": HTTP "+code+". Retrying.";
        return stage+": bad response. Retrying.";
    }

    static JsonObject post(String operation,JsonObject request)throws IOException{
        if(!operation.equals("start")&&!operation.equals("verify")&&!operation.equals("challenge")&&!operation.equals("claim")&&!operation.equals("lookup"))
            throw new IllegalArgumentException("Invalid cosmetics call");
        byte[] payload=request.toString().getBytes(StandardCharsets.UTF_8);
        if(payload.length>4096)throw new IOException("Cosmetics request too large");
        HttpsURLConnection conn=(HttpsURLConnection)new URL((PUBLIC?ORIGIN.replace("/gore-cosmetics/","/gore-cosmetics-public/"):ORIGIN)+operation).openConnection();
        try{
            if(!PUBLIC)conn.setRequestProperty("X-Gore-Preview",previewToken());
            conn.setInstanceFollowRedirects(false);conn.setUseCaches(false);
            conn.setConnectTimeout(3500);conn.setReadTimeout(readTimeout(operation));
            conn.setRequestMethod("POST");conn.setDoOutput(true);conn.setFixedLengthStreamingMode(payload.length);
            conn.setRequestProperty("Content-Type","application/json");
            conn.setRequestProperty("User-Agent","GoreClient/0.1.8 (Java; cosmetics)");
            conn.setRequestProperty("Accept","application/json");
            if(!Privacy.counted())conn.setRequestProperty("X-Gore-Count","off");
            conn.setRequestProperty("Cache-Control","no-store");
            try(OutputStream out=conn.getOutputStream()){out.write(payload);}
            int response=conn.getResponseCode();
            if(response!=200)throw new Refused(response);
            String type=conn.getContentType();
            if(type==null||!type.toLowerCase(java.util.Locale.ROOT).startsWith("application/json")
                    ||conn.getContentLength()>8192)throw new IOException("Unexpected cosmetics response");
            try(InputStream in=conn.getInputStream()){
                byte[] buf=new byte[1024];
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                long deadline=System.nanoTime()+7_000_000_000L;
                for(int n;(n=in.read(buf))!=-1;){
                    if(System.nanoTime()-deadline>=0||n>8192-bytes.size())throw new IOException("Cosmetics response too large");
                    bytes.write(buf,0,n);
                }
                JsonElement json=new JsonParser().parse(new String(bytes.toByteArray(),StandardCharsets.UTF_8));
                if(!json.isJsonObject())throw new IOException("Unexpected cosmetics body");
                return json.getAsJsonObject();
            }
        }catch(IllegalArgumentException|IllegalStateException ex){
            throw new IOException("Invalid cosmetics response");
        }finally{conn.disconnect();}
    }

    static String text(JsonObject json,String key,String pattern)throws IOException{
        JsonElement node=json.get(key);
        if(node==null||!node.isJsonPrimitive()||!node.getAsJsonPrimitive().isString())throw new IOException("Invalid cosmetics result");
        String value=node.getAsString();
        if(!value.matches(pattern))throw new IOException("Invalid cosmetics result");
        return value;
    }

    private static final java.nio.file.Path PREVIEW=java.nio.file.Paths.get(
        System.getenv("GORE_PREVIEW_DATA") == null ? System.getenv("LOCALAPPDATA") : System.getenv("GORE_PREVIEW_DATA"),"GoreClient-Preview","cosmetics-v4");

    static boolean previewEnabled(){
        return java.nio.file.Files.isRegularFile(PREVIEW.resolve("access"));
    }

    private static String previewToken() throws IOException {
        java.nio.file.Path path=PREVIEW.resolve("access");
        if(java.nio.file.Files.size(path)!=64)throw new IOException("Preview unavailable");
        String token=new String(java.nio.file.Files.readAllBytes(path),StandardCharsets.US_ASCII);
        if(!token.matches("[0-9a-f]{64}"))throw new IOException("Invalid preview access");
        return token;
    }

    static void report(String status){
        if(PUBLIC)return;
        try{
            java.nio.file.Files.write(PREVIEW.resolve("verification.txt"),status.getBytes(StandardCharsets.US_ASCII),
                java.nio.file.StandardOpenOption.CREATE_NEW);
        }catch(IOException ignored){}
    }

    private GoreCosmeticsHttp(){}
}

