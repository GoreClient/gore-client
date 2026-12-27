package gg.gore.client.performance.p06.beacon;

import gg.gore.client.performance.p05.P05StackGuard;
import net.fabricmc.loader.api.*;
import net.fabricmc.loader.api.metadata.ModOrigin;
import java.io.InputStream;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Checks the archives before the mixins apply and the classes before they are changed. */
public final class BeaconShellGuard {
    private static final boolean REQUESTED=Boolean.getBoolean("gore.performance.p06BeaconShell")
            &&!Boolean.getBoolean("gore.performance.p06BeaconShell.forceOff")
            &&ByteOrder.nativeOrder()==ByteOrder.LITTLE_ENDIAN;
    private static final String[][] GAME={
        {"C_42182049","517cc0033ba4d39fe46a011386a2bbd2aab075e94e12581be26f55138150d04f"},
        {"C_92307791","2a249188b6936f45c8e9aaa8fd5cbe2b0f71dfa9de2a9d5045be4e326f6ed1b4"},
        {"C_92307791$C_89391134","e1da8fa0f241e48dae71173bb77affcf3f48e37beda90e1a6d414a61adaa8935"},
        {"C_62577213","ba3a4d58b237c7736e08f46ae2b5335553cb900b1ae305938f11fffa399729a9"},
        {"C_37925375","da8c2ee8cc8077a67a9fd6cfa54f5a8352a5178a047b6d0ff2b76a83e499e326"},
        {"C_93396801","3b3a7983bcc0be0d553f09b616316215b3f2d6ec698fb377307a3cf073a0092b"},
        {"C_93396801$C_25517371","8ce17f6c85039a87bf6bf930c458e0d11b6914a4d90d3535337c18c7db493421"},
        {"C_93396801$35710407","60ea378d5786911ce85cfdd097783da3bf91e18fc58e3cd5c28508da6a6f0a84"},
        {"C_93396801$84289903","75b5df54bd2e15484e5ccc94bac7f38b15202eff09c9cfe9584a5cc7f7d97643"},
        {"C_26773790","3ee7d21e071e21c8c0440990afe159b2fed56794875d6d057b742edae0d8a14e"},
        {"C_26773790$53981484","681659eda93a55f72fa15565be7324d9ef67f518355338848747ae1bf32ada59"},
        {"C_28271920","662ab2e5f00b061fff0d0a317ecbcdca6e1cd50adf45eafad03a9c6563b18b4f"},
        {"C_28271920$C_78249581","8a4f79d260eead2cf5714ab13f4327889f1b429e183015e1a2e81b923fe5b43e"},
        {"C_28271920$C_83569783","5b90e7c7136afe630fd7612222225e963b0afd17adb673ae19b7371ac698ffc0"},
        {"C_90362304","0456533d7d0058cf2b3aedac1485b192d7b01578b981885cb64b9c083f7ebb07"},
        {"C_96603444","3e1535f44354d963697fc5948816ed9b04281f99c1b7e17f822083083972e7bc"}
    };
    private static volatile int archiveDecision;
    private static volatile boolean bufferVerified, beaconWoven, startupVerified;
    private static boolean full;
    private BeaconShellGuard(){}
    public static boolean requested(){return REQUESTED;}
    public static boolean allowed(){return archiveDecision==1&&bufferVerified&&beaconWoven&&startupVerified;}
    public static boolean archiveAllowed(){return archiveDecision==1;}
    public static boolean bufferVerified(){return bufferVerified;}
    public static boolean beaconWoven(){return beaconWoven;}
    static boolean full(){return full;}
    static void bufferVerified(boolean value){bufferVerified=value;}
    static void markBeaconWoven(){beaconWoven=true;}
    static void startupVerified(boolean value){startupVerified=value;}
    public static synchronized boolean preflight(){
        if(!REQUESTED)return false;
        if(archiveDecision!=0)return archiveDecision==1;
        FabricLoader loader=FabricLoader.getInstance();
        try{
            // Do not cache a decision from a partially populated loader.
            if(!loader.getClass().getName().equals("net.fabricmc.loader.impl.FabricLoaderImpl"))return false;
            java.lang.reflect.Field f=loader.getClass().getDeclaredField("frozen");
            f.setAccessible(true);if(!f.getBoolean(loader))return false;
        }catch(Exception|LinkageError e){return false;}
        archiveDecision=verify(loader)?1:-1;
        return archiveDecision==1;
    }
    private static boolean verify(FabricLoader loader){
        try{
            Set<String> roots=new HashSet<>();
            for(ModContainer m:loader.getAllMods())if(!m.getContainingMod().isPresent())roots.add(m.getMetadata().getId());
            Set<String> expected=new HashSet<>(Arrays.asList("java","minecraft","fabricloader","gore_client"));
            full=roots.contains("celeritas");
            if(full)expected.addAll(Arrays.asList("celeritas","pylon","sarcio","osl","asynclogger","dynamic_fps"));
            if(!roots.equals(expected)||loader.getAllMods().size()!=(full?51:5))return false;
            if(!P05StackGuard.approvedMods(loader.getAllMods()))return false;
            if(full){
                try(InputStream in=Files.newInputStream(path(loader.getModContainer("celeritas").get()))){
                    if(!"0bdaa58799a527e6fd7d6bb7c8f9c636fab025e09d2e53817a1cb8cf2fdd93ad".equals(hash(in)))return false;
                }
            }
            try(ZipFile zip=new ZipFile(path(loader.getModContainer("minecraft").get()).toFile())){
                for(String[] pin:GAME){
                    ZipEntry e=zip.getEntry("net/minecraft/unmapped/"+pin[0]+".class");
                    if(e==null)return false;
                    try(InputStream in=zip.getInputStream(e)){if(!pin[1].equals(hash(in)))return false;}
                }
            }
            return true;
        }catch(Exception|LinkageError e){return false;}
    }
    private static Path path(ModContainer m){
        return m.getOrigin().getKind()==ModOrigin.Kind.PATH&&m.getOrigin().getPaths().size()==1
                ?m.getOrigin().getPaths().get(0):null;
    }
    private static String hash(InputStream in)throws Exception{
        MessageDigest d=MessageDigest.getInstance("SHA-256");byte[] b=new byte[8192];
        for(int n;(n=in.read(b))!=-1;)d.update(b,0,n);
        StringBuilder h=new StringBuilder();
        for(byte v:d.digest())h.append(Character.forDigit((v&255)>>>4,16)).append(Character.forDigit(v&15,16));
        return h.toString();
    }
}
