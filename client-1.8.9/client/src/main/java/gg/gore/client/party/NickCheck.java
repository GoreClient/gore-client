package gg.gore.client.party;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.text.LiteralText;

/**
 * "/gorenick name": is this a real account or a nickname? Compares what this server shows everybody with Mojang's public list of names.
 * It only ever says yes, no or not sure. Who is behind a nickname is never looked up, shown or kept.
 */
public final class NickCheck {
    enum Verdict {
        NO_ACCOUNT("\u00a7cLooks nicked.\u00a7r No Minecraft account has this name."),
        OTHER_ACCOUNT("\u00a7cLooks nicked.\u00a7r The name belongs to an account that is not this player."),
        OTHER_SKIN("\u00a7eCould be nicked.\u00a7r The skin comes from a different name."),
        REAL("\u00a7aLooks real.\u00a7r The name and the account match."),
        NAME_ONLY("\u00a7eNot sure.\u00a7r An account has this name, but the server does not show enough to compare."),
        OFFLINE("Could not reach Mojang. Try again in a moment.");
        final String text;
        Verdict(String text){this.text=text;}
    }
    private static final String PLACE="https://api.minecraftservices.com/minecraft/profile/lookup/name/";
    private static final AtomicReference<String> answer=new AtomicReference<>();
    private static volatile boolean busy;
    private static long last;

    private NickCheck() {}

    public static boolean command(Minecraft game,String line){
        if(!line.equals("/gorenick")&&!line.startsWith("/gorenick "))return false;
        String name=line.substring(9).trim();
        if(!name.matches("[A-Za-z0-9_]{1,16}")){say(game,"Type /gorenick and a player's name.");return true;}
        long now=System.nanoTime();
        if(busy||last!=0&&now-last<2_000_000_000L){say(game,"One at a time, please wait a moment.");return true;}
        last=now;
        final GameProfile seen=seen(game,name);
        // Some servers give everybody an id of their own. Ours shows whether this one does.
        final boolean ids=game.player!=null&&game.getSession().getProfile().getId()!=null
            &&game.getSession().getProfile().getId().equals(own(game));
        final UUID id=seen==null||!ids||seen.getId()==null||seen.getId().version()==3?null:seen.getId();
        final String skin=seen==null?null:skinName(seen);
        final String shown=seen==null?name:seen.getName();
        busy=true;
        Thread ask=new Thread(()->{
            try{answer.set(shown+": "+judge(lookup(shown),id,skin,shown).text);}
            finally{busy=false;}
        },"Gore nick check");
        ask.setDaemon(true);ask.start();
        return true;
    }
    public static void tick(Minecraft game){
        if(answer.get()==null)return;
        String line=answer.getAndSet(null);
        if(line!=null)say(game,line);
    }
    /** found: null when Mojang did not answer, empty when nobody has the name, else the account's id. */
    static Verdict judge(String found,UUID id,String skin,String name){
        if(found==null)return Verdict.OFFLINE;
        if(found.isEmpty())return Verdict.NO_ACCOUNT;
        if(id!=null&&!id.toString().replace("-","").equalsIgnoreCase(found))return Verdict.OTHER_ACCOUNT;
        if(skin!=null&&!skin.equalsIgnoreCase(name))return Verdict.OTHER_SKIN;
        return id==null?Verdict.NAME_ONLY:Verdict.REAL;
    }
    /** The name inside the signed skin. Only compared, never shown. */
    static String skinName(GameProfile profile){
        try{
            for(Property p:profile.getProperties().get("textures")){
                JsonObject o=new JsonParser().parse(new String(Base64.getDecoder().decode(p.getValue()),StandardCharsets.UTF_8)).getAsJsonObject();
                if(o.has("profileName"))return o.get("profileName").getAsString();
            }
        }catch(RuntimeException odd){}
        return null;
    }
    private static String lookup(String name){
        HttpURLConnection line=null;
        try{
            line=(HttpURLConnection)new URL(PLACE+name).openConnection();
            line.setInstanceFollowRedirects(false);line.setConnectTimeout(5000);line.setReadTimeout(5000);
            line.setRequestProperty("User-Agent","GoreClient");
            int code=line.getResponseCode();
            if(code==404||code==204)return "";
            if(code!=200)return null;
            ByteArrayOutputStream all=new ByteArrayOutputStream();
            try(InputStream in=line.getInputStream()){
                byte[] part=new byte[1024];
                for(int n;(n=in.read(part))>0;){all.write(part,0,n);if(all.size()>8192)return null;}
            }
            String id=new JsonParser().parse(new String(all.toByteArray(),StandardCharsets.UTF_8)).getAsJsonObject().get("id").getAsString();
            return id.replace("-","");
        }catch(IOException|RuntimeException away){return null;}
        finally{if(line!=null)line.disconnect();}
    }
    private static UUID own(Minecraft game){
        GameProfile p=game.player.getGameProfile();
        GameProfile row=seen(game,p.getName());
        return row==null?p.getId():row.getId();
    }
    private static GameProfile seen(Minecraft game,String name){
        if(game.getNetworkHandler()!=null)for(net.minecraft.client.network.PlayerInfo row:game.getNetworkHandler().getOnlinePlayers()){
            GameProfile p=row.getProfile();
            if(p!=null&&name.equalsIgnoreCase(p.getName()))return p;
        }
        if(game.world!=null)for(Object o:game.world.players){
            GameProfile p=((PlayerEntity)o).getGameProfile();
            if(p!=null&&name.equalsIgnoreCase(p.getName()))return p;
        }
        return null;
    }
    private static void say(Minecraft game,String line){
        if(game.gui!=null&&game.world!=null)game.gui.getChat().addMessage(new LiteralText("\u00a74[Gore]\u00a7r "+line));
    }
}
