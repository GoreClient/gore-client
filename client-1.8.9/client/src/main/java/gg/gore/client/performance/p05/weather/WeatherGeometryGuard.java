package gg.gore.client.performance.p05.weather;

import gg.gore.client.performance.p05.WeatherColumnStackGuard;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import java.io.InputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.lang.reflect.Field;
import java.util.*;
import java.nio.ByteOrder;
import java.util.zip.*;

/** Additional exact byte pins for the geometry ABI, on top of the existing weather root guard. */
public final class WeatherGeometryGuard {
    private static final String[][] GAME={
        {"C_93396801","3b3a7983bcc0be0d553f09b616316215b3f2d6ec698fb377307a3cf073a0092b"},
        {"C_93396801$C_25517371","8ce17f6c85039a87bf6bf930c458e0d11b6914a4d90d3535337c18c7db493421"},
        {"C_93396801$35710407","60ea378d5786911ce85cfdd097783da3bf91e18fc58e3cd5c28508da6a6f0a84"},
        {"C_93396801$84289903","75b5df54bd2e15484e5ccc94bac7f38b15202eff09c9cfe9584a5cc7f7d97643"},
        {"C_26773790","3ee7d21e071e21c8c0440990afe159b2fed56794875d6d057b742edae0d8a14e"},
        {"C_26773790$53981484","681659eda93a55f72fa15565be7324d9ef67f518355338848747ae1bf32ada59"},
        {"C_28271920","662ab2e5f00b061fff0d0a317ecbcdca6e1cd50adf45eafad03a9c6563b18b4f"},
        {"C_28271920$C_78249581","8a4f79d260eead2cf5714ab13f4327889f1b429e183015e1a2e81b923fe5b43e"},
        {"C_28271920$C_83569783","5b90e7c7136afe630fd7612222225e963b0afd17adb673ae19b7371ac698ffc0"},
        {"C_90362304","0456533d7d0058cf2b3aedac1485b192d7b01578b981885cb64b9c083f7ebb07"}
    };
    private static final boolean REQUESTED=Boolean.getBoolean("gore.performance.p06WeatherGeometry")
            && !Boolean.getBoolean("gore.performance.p06WeatherGeometry.forceOff")
            && ByteOrder.nativeOrder()==ByteOrder.LITTLE_ENDIAN;
    // 0 unverified, 1 admitted, -1 rejected. Only preflight may publish.
    private static volatile int decision;
    private static int verificationRuns;
    private static long verificationNanos;
    private static long verificationFinishedAt;
    public static boolean requested(){return REQUESTED;}
    public static boolean allowed(){return decision==1;}
    public static synchronized boolean preflight(){
        if(!REQUESTED)return false;
        if(decision!=0)return decision==1;
        // Pinned Fabric 0.19.5 Knot.init calls load/freeze/finishModLoading
        // before Mixin initialization or preLaunch entrypoints. Never hash
        // or cache rejection against a partly constructed mod list.
        FabricLoader loader=FabricLoader.getInstance();
        try{
            if(!"net.fabricmc.loader.impl.FabricLoaderImpl".equals(loader.getClass().getName()))return false;
            Field frozen=loader.getClass().getDeclaredField("frozen");
            frozen.setAccessible(true);
            if(!frozen.getBoolean(loader))return false;
        }catch(Exception|LinkageError unsupported){return false;}
        long begin=System.nanoTime();
        verificationRuns++;
        boolean admitted=verify();
        verificationNanos=System.nanoTime()-begin;
        verificationFinishedAt=System.nanoTime();
        decision=admitted?1:-1;
        System.out.printf(Locale.ROOT,"[Gore weather geometry] preflight admitted=%s mods=%d %.3f ms%n",
                admitted,loader.getAllMods().size(),verificationNanos/1000000d);
        return admitted;
    }
    private static boolean verify(){
        try{
            FabricLoader l=FabricLoader.getInstance();
            // Only the two independently verified root sets; reject unsupported
            // subsets and unknown roots before doing expensive archive IO.
            Set<String> roots=new HashSet<>();
            for(ModContainer m:l.getAllMods())if(!m.getContainingMod().isPresent())roots.add(m.getMetadata().getId());
            Set<String> expected=new HashSet<>(Arrays.asList("java","minecraft","fabricloader","gore_client"));
            boolean full=roots.contains("celeritas");
            if(full)expected.addAll(Arrays.asList("celeritas","pylon","sarcio","osl","asynclogger","dynamic_fps"));
            if(!roots.equals(expected)||l.getAllMods().size()!=(full?51:5))return false;
            if(!WeatherColumnStackGuard.allowed())return false;
            // Geometry has only been audited with 04 (or Standard).
            if(full){
                try(InputStream in=Files.newInputStream(path(l.getModContainer("celeritas").get()))){
                    if(!"0bdaa58799a527e6fd7d6bb7c8f9c636fab025e09d2e53817a1cb8cf2fdd93ad".equals(hash(in)))return false;
                }
            }
            try(ZipFile z=new ZipFile(path(l.getModContainer("minecraft").get()).toFile())){
                for(String[] pin:GAME){
                    ZipEntry e=z.getEntry("net/minecraft/unmapped/"+pin[0]+".class");
                    if(e==null)return false;
                    try(InputStream in=z.getInputStream(e)){if(!pin[1].equals(hash(in)))return false;}
                }
            }
            return true;
        }catch(Exception|LinkageError e){return false;}
    }
    private static Path path(ModContainer m){return m.getOrigin().getPaths().size()==1?m.getOrigin().getPaths().get(0):null;}
    private static String hash(InputStream in)throws Exception{
        MessageDigest d=MessageDigest.getInstance("SHA-256");byte[] b=new byte[8192];
        for(int n;(n=in.read(b))!=-1;)d.update(b,0,n);
        StringBuilder h=new StringBuilder();for(byte v:d.digest())h.append(Character.forDigit((v&255)>>>4,16)).append(Character.forDigit(v&15,16));return h.toString();
    }
}
