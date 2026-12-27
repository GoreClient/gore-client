package dev.goreclient.port1710.studio;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.UUID;

/** Pseudonymous scope tags, not proof of server membership or anonymity. No address leaves this class. */
public final class PresenceScope {
    private PresenceScope(){}
    public static String digest(String value){
        try{
            byte[] bytes=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            String hex="0123456789abcdef";
            StringBuilder out=new StringBuilder(64);
            for(byte b:bytes)out.append(hex.charAt((b&255)>>>4)).append(hex.charAt(b&15));
            return out.toString();
        }catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    public static String scope(String raw){
        if(raw==null||raw.length()>300)return null;
        String address=raw.trim().toLowerCase(Locale.ROOT);
        if(address.isEmpty()||!address.matches("[a-z0-9._:\\[\\]-]+"))return null;
        boolean bracket=address.startsWith("[");
        int end=bracket?address.indexOf(']')+1:address.indexOf(':');
        if(bracket&&end<3)return null;
        if(!bracket&&address.indexOf(':')!=address.lastIndexOf(':'))return null;
        if(end<0)end=address.length();
        String host=address.substring(0,end);
        if(host.endsWith("."))host=host.substring(0,host.length()-1);
        if(host.isEmpty())return null;
        int port=25565;
        if(end<address.length()){
            if(address.charAt(end)!=':'||!address.substring(end+1).matches("[0-9]{1,5}"))return null;
            port=Integer.parseInt(address.substring(end+1));
            if(port<=0||port>65535)return null;
        }
        return digest("gore:server:v2:"+(bracket?host:site(host))+":"+port);
    }
    /** hypixel.net and mc.hypixel.net are one place to players, so they share one label. Only names in our own tab list are ever asked for. */
    static String site(String host){
        String[] parts=host.split("\\.",-1);
        int n=parts.length;
        if(n<3||host.matches("[0-9.]+"))return host;
        int keep=parts[n-1].length()==2&&parts[n-2].length()<=3?3:2;   // example.co.uk, example.com.br
        return n<=keep?host:String.join(".",java.util.Arrays.copyOfRange(parts,n-keep,n));
    }
    static String tag(String scope,UUID id){
        return digest("gore:look:v2:"+scope+":"+id.toString().replace("-",""));
    }
    static String binding(UUID user,String cape){
        return "c"+digest("gore:local:v2:"+user+":"+cape).substring(0,22);
    }
    static boolean viewing(String preference,boolean exists){
        return "show".equals(preference)||(!exists&&"".equals(preference));
    }
    static boolean localOnly(String audience,boolean oldHidden,boolean exists){
        return exists? !("ready".equals(audience)||audience.matches("c[0-9a-f]{22}")) : oldHidden;
    }
    static boolean eligible(String audience,UUID user,String cape){
        return user!=null&&user.version()==4&&binding(user,cape).equals(audience);
    }
}