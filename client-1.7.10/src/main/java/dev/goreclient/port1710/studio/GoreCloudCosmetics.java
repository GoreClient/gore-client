package dev.goreclient.port1710.studio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Session;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.client.resource.Identifier;

/** Verified badge and equipped cape on the current encrypted server. Visibility is local. */
public final class GoreCloudCosmetics {
    private static final int MAX_LOOKS=512;
    private static final long SECOND=1_000_000_000L;
    private static final Path PREF=Paths.get("config","gore-cosmetics-visibility.txt");
    // The production launcher enables this only after the isolated Worker/domain are verified.
    private static final boolean LIVE=GoreCosmeticsHttp.available();
    // One profile at a time. A failed or skipped check is tried again. Never persist the temporary private key.
    private static final AtomicBoolean started=new AtomicBoolean();
    private static final AtomicBoolean checking=new AtomicBoolean();
    private static volatile int checkFailures;
    private static volatile long nextCheck;
    private static volatile LaunchGrant grant;
    private static volatile String verification="Checking your account...";
    private static final class LaunchGrant {
        final Session owner;
        final java.security.KeyPair keys;
        final String seal;
        final long expires;
        LaunchGrant(Session session,java.security.KeyPair keys,String seal,long expires){
            this.owner=session;this.keys=keys;this.seal=seal;this.expires=expires;
        }
    }
    private static String encode(byte[] value){
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }
    public static void sessionChanged(Minecraft game, Session previous, Session next){
        if(!LIVE)return;
        LaunchGrant current=grant;
        if(current!=null && previous!=null && next!=null && current.owner==previous &&
           previous.getProfile().getId().equals(next.getProfile().getId())){
            grant=new LaunchGrant(next,current.keys,current.seal,current.expires);
            if(account==previous)account=next;
            return;
        }
        grant=null;party=null;
        reset();
        verification="Checking your account...";
        started.set(false);checkFailures=0;nextCheck=0;
        startup(game);
    }
    public static void startup(Minecraft game){
        if(!LIVE||game==null||!wanted()||!started.compareAndSet(false,true))return;
        check(game,null);
    }
    /** With everything switched off there is no reason to talk to our service at all. */
    private static boolean wanted(){
        return Privacy.online()||Privacy.counted()||StudioConfig.Mod.PARTY.enabled||dev.goreclient.port1710.party.SupportInfo.wanted();
    }
    /** The switch for capes and badges was used. Our place on the server ends with the connection, or after 5 minutes at the latest. */
    static void sharingChanged(){
        generation++;intent++;looks.clear();queue.clear();failed=0;nextLookup=0;lastLookup=0;nextClaim=0;
        lookupState="";acknowledged=false;status="";
    }
    /** Minecraft keeps one pending login per account, so never prove ownership while a server login is under way. */
    private static boolean quiet(Minecraft game,ClientPlayNetworkHandler joined){
        return joined==null?game.world==null&&game.getCurrentServerEntry()==null
            :game.world!=null&&game.player!=null&&game.getNetworkHandler()==joined;
    }
    // Quick join is on a server before the first check can finish. Try again there, then less and less often.
    private static void recheck(Minecraft game,long now){
        if(ready(game)||checking.get()||game.player.ticks<20||nextCheck!=0&&now-nextCheck<0)return;
        check(game,game.getNetworkHandler());
    }
    private static void check(Minecraft game,ClientPlayNetworkHandler joined){
        if(!checking.compareAndSet(false,true))return;
        boolean queued=false;
        try{
            if(GoreCosmeticsHttp.publicEnabled())GoreCosmetics.bindAccount(self(game));
            final Session session=game.getSession();
            final MinecraftSessionService service=game.getSessionService();
            final GameProfile profile=session==null?null:session.getProfile();
            if(profile==null||profile.getId()==null||profile.getId().version()!=4||
               profile.getName()==null||!profile.getName().matches("[A-Za-z0-9_]{3,16}")||
               !canProve(service)||!quiet(game,joined)){
                later();GoreCosmeticsHttp.report("ACCOUNT_UNAVAILABLE");verification="Local only. Account check unavailable.";return;
            }
            IO.execute(()->{
                try{
                    java.security.KeyPairGenerator generator=java.security.KeyPairGenerator.getInstance("EC");
                    generator.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
                    java.security.KeyPair keys=generator.generateKeyPair();
                    String pub=encode(keys.getPublic().getEncoded());
                    String id=wire(profile.getId());
                    JsonObject begin=new JsonObject();
                    begin.addProperty("key",pub);
                    JsonObject challenge=GoreCosmeticsHttp.post("start",begin);
                    String ticket=GoreCosmeticsHttp.text(challenge,"ticket","[0-9a-f]{64}");
                    String binding=PresenceScope.digest("gore:start:v4:"+ticket+":"+pub).substring(0,40);
                    if(!binding.equals(GoreCosmeticsHttp.text(challenge,"serverId","[0-9a-f]{40}"))||
                       game.getSession()!=session||!quiet(game,joined)||!canProve(service)){
                        later();GoreCosmeticsHttp.report("SKIPPED");verification="Checking your account...";return;
                    }
                    service.joinServer(profile,session.getAccessToken(),binding);
                    begin.addProperty("ticket",ticket);
                    begin.addProperty("name",profile.getName());
                    JsonObject result=GoreCosmeticsHttp.post("verify",begin);
                    if(!id.equals(GoreCosmeticsHttp.text(result,"id","[0-9a-f]{32}"))||game.getSession()!=session){
                        later();GoreCosmeticsHttp.report("MISMATCH");verification="Local only. Account changed.";return;
                    }
                    String seal=GoreCosmeticsHttp.text(result,"seal","[0-9a-f]{64}");
                    long expires=result.get("expires").getAsLong();
                    grant=new LaunchGrant(session,keys,seal,expires);
                    party=partyPass(result,id,pub,expires,keys);
                    checkFailures=0;nextCheck=0;
                    verification="";GoreCosmeticsHttp.report("VERIFIED");
                }catch(GoreCosmeticsHttp.Refused failure){
                    later();GoreCosmeticsHttp.report("HTTP_"+failure.code);
                    verification=failure.code==583?"Local only. Minecraft refused verification (403).":
                        "Local only. Verification unavailable ("+failure.code+").";
                }catch(Exception failure){
                    later();verification="Local only. Account check failed.";GoreCosmeticsHttp.report("CHECK_FAILED");
                }finally{checking.set(false);}
            });
            queued=true;
        }catch(RuntimeException unavailable){later();verification="Local only. Account check unavailable.";}
        finally{if(!queued)checking.set(false);}
    }
    // 10 s, 20 s, 40 s ... then every 10 minutes.
    private static void later(){
        int tries=Math.min(6,checkFailures++);
        nextCheck=System.nanoTime()+Math.min(600L,10L<<tries)*SECOND;
    }
    private static volatile dev.goreclient.port1710.party.PartyPass party;
    /** Null until this account is checked and the service hands out party passes. */
    public static dev.goreclient.port1710.party.PartyPass partyPass(){return grant==null?null:party;}
    /** This account passed the check, whatever it was given. */
    public static boolean checked(){return grant!=null;}
    /** Account checks are part of this build. Not in tests with a pretend account. */
    public static boolean online(){return GoreCosmeticsHttp.publicEnabled();}
    // Optional part of the sign-in answer. Without it cosmetics work as before and parties stay unavailable.
    private static dev.goreclient.port1710.party.PartyPass partyPass(JsonObject result,String id,String pub,long expires,java.security.KeyPair keys){
        try{
            JsonElement part=result.get("party");
            if(part==null||!part.isJsonObject())return null;
            JsonObject pass=part.getAsJsonObject();
            return new dev.goreclient.port1710.party.PartyPass(id,GoreCosmeticsHttp.text(pass,"name","[A-Za-z0-9_]{1,16}"),pub,expires,
                GoreCosmeticsHttp.text(pass,"seal","[0-9a-f]{64}"),keys.getPrivate());
        }catch(IOException|RuntimeException malformed){return null;}
    }
    private static boolean ready(Minecraft game){
        LaunchGrant current=grant;
        return current!=null&&game!=null&&current.owner==game.getSession()&&current.expires>System.currentTimeMillis()/1000L;
    }
    private static JsonObject signedRequest(LaunchGrant current,String id,String ticket,String realm,String cape,boolean share)throws IOException{
        try{
            String message="gore:appearance:v4:"+current.seal+":"+ticket+":"+realm+":"+cape+":"+share;
            java.security.Signature signer=java.security.Signature.getInstance("SHA256withECDSA");
            signer.initSign(current.keys.getPrivate());
            signer.update(message.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            JsonObject request=new JsonObject();
            request.addProperty("id",id);
            request.addProperty("key",encode(current.keys.getPublic().getEncoded()));
            request.addProperty("seal",current.seal);
            request.addProperty("expires",current.expires);
            request.addProperty("signature",encode(signer.sign()));
            return request;
        }catch(java.security.GeneralSecurityException failure){throw new IOException("Cannot sign appearance");}
    }
    private static String publicRealm(String realm)throws IOException{
        if(!GoreCosmeticsHttp.publicEnabled())return realm;
        return publicDigest("gore:public:scope:v1:"+realm);
    }
    private static String publicDigest(String data)throws IOException{
        try{
            byte[] bytes=java.security.MessageDigest.getInstance("SHA-256").digest(
                    data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder(64);
            for(byte b:bytes){out.append(Character.forDigit((b>>>4)&15,16));out.append(Character.forDigit(b&15,16));}
            return out.toString();
        }catch(java.security.GeneralSecurityException ex){throw new IOException("Cosmetics signing unavailable");}
    }
    private static JsonObject publicRequest(String lane,LaunchGrant current,String realm,JsonArray tags)throws IOException{
        if(current==null||current.expires<=System.currentTimeMillis()/1000L)
            throw new IOException("Cosmetics verification required");
        long stamp=System.currentTimeMillis()/1000L;
        UUID uuid=current.owner.getProfile().getId();
        if(uuid==null)throw new IOException("Cosmetics account unavailable");
        byte[] random=new byte[32];
        new java.security.SecureRandom().nextBytes(random);
        StringBuilder nonce=new StringBuilder(64), joined=new StringBuilder();
        for(byte b:random){nonce.append(Character.forDigit((b>>>4)&15,16));nonce.append(Character.forDigit(b&15,16));}
        if(tags!=null)for(JsonElement tag:tags){if(joined.length()!=0)joined.append(',');joined.append(tag.getAsString());}
        String transcript=publicDigest("gore:public:v1:"+lane+":"+realm+":"+stamp+":"+nonce+":"+joined);
        JsonObject request=signedRequest(current,wire(uuid),transcript,realm,lane,false);
        request.addProperty("scope",realm);request.addProperty("stamp",stamp);
        request.addProperty("nonce",nonce.toString());
        // Tells the service that this version survives cape names it does not know.
        if(tags!=null){request.add("tags",tags);request.addProperty("capes",2);}
        return request;
    }
    private static boolean canProve(MinecraftSessionService service){
        if(service==null||service.getClass()!=com.mojang.authlib.yggdrasil.YggdrasilMinecraftSessionService.class)return false;
        Object http=((com.mojang.authlib.yggdrasil.YggdrasilMinecraftSessionService)service).getAuthenticationService();
        if(http==null||http.getClass()!=com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService.class)return false;
        org.apache.logging.log4j.Logger logger=org.apache.logging.log4j.LogManager.getLogger("com.mojang.authlib.HttpAuthenticationService");
        return !logger.isDebugEnabled()&&!logger.isTraceEnabled();
    }

    private static final AtomicBoolean busy=new AtomicBoolean();
    private static final Executor IO=Executors.newSingleThreadExecutor(task->{
        Thread worker=new Thread(task,"Gore cosmetics network");worker.setDaemon(true);return worker;
    });
    private static final Map<UUID,Look> looks=new LinkedHashMap<>();
    private static ClientPlayNetworkHandler connection;
    private static Object world;
    private static Session account;
    private static final LookQueue queue=new LookQueue();
    private static final Map<String,UUID> met=new LinkedHashMap<String,UUID>(){
        private static final long serialVersionUID=1L;
        @Override protected boolean removeEldestEntry(Map.Entry<String,UUID> oldest){return size()>MAX_LOOKS;}
    };
    private static long lastLookup;
    private static int generation,failed;
    private static long nextLookup;
    private static boolean wasReady;
    private static String status="";
    private static volatile Lookup completed;
    private static volatile Publication published;


    private static final Path AUDIENCE=Paths.get("config","gore-cosmetics-audience.txt");
    private static final class Consent {
        static String audience=GoreCosmeticsHttp.publicEnabled()?"":CapePreferences.read(AUDIENCE);
        static boolean show=PresenceScope.viewing(CapePreferences.read(PREF),java.nio.file.Files.exists(PREF,java.nio.file.LinkOption.NOFOLLOW_LINKS));
    }
    private static volatile int intent;
    private static long nextClaim;
    private static String scope;
    // Current account + connection only. Don't repeat a provider refusal until this changes or the player deliberately re-equips.
    private static String proofDenied="";
    private static String lookupState="";
    private static boolean lookupDenied;
    private static int boundIntent=-1;
    private static GoreCosmetics.Cape boundCape;
    private static boolean sharing;
    // The server saying yes does not mean another player has drawn us yet.
    private static boolean acknowledged;
    // Never hash profiles every frame. Invalidate on a world/account change or a wardrobe action.
    private static boolean selectionReady(Minecraft game){
        if(!LIVE||game==null||account==null||account!=game.getSession())return false;
        GoreCosmetics.Cape selected=GoreCosmetics.cape();
        if(boundIntent!=intent||boundCape!=selected){
            boundIntent=intent;boundCape=selected;
            UUID owner=self(game);
            // Public presence always carries a badge, even with no custom cape.
            // Only test builds read the old account and cape link.
            sharing=GoreCosmeticsHttp.publicEnabled()?GoreCosmetics.boundTo(owner)
                :PresenceScope.eligible(Consent.audience,owner,selected.shareKey());
        }
        return sharing;
    }
    private static final class Look {
        final GoreCosmetics.Cape cape;
        final long deadline;
        Look(GoreCosmetics.Cape cape,long deadline){this.cape=cape;this.deadline=deadline;}
    }
    private static final class Lookup {
        final int generation;
        final List<UUID> requested;
        final Map<UUID,Look> result;
        final int responseCode;
        Lookup(int generation,List<UUID> requested,Map<UUID,Look> result,int responseCode){
            this.responseCode=responseCode;
            this.generation=generation;this.requested=requested;this.result=result;
        }
    }
    private static final class Publication {
        final int revision;
        final boolean success,upstreamDenied;
        final String message;
        Publication(int revision,String message,boolean success,boolean upstreamDenied){
            this.revision=revision;this.message=message;this.success=success;this.upstreamDenied=upstreamDenied;
        }
    }

    private GoreCloudCosmetics(){}
    // A local display preference, independent of identity, wardrobe and lease renewal.
    public static boolean viewing(){return Consent.show;}
    private static String displayError="";
    public static void toggleViewing(){
        boolean enable=!Consent.show;
        try{
            CapePreferences.write(PREF,enable?"show":"hide");
            Consent.show=enable;
            displayError="";
            generation++;looks.clear();queue.clear();failed=0;nextLookup=0;lastLookup=0;
            lookupState="";
        }catch(IOException|SecurityException ex){
            displayError="Could not save the display setting.";
        }
    }
    public static String wardrobeState(Minecraft game){
        if(!displayError.isEmpty())return displayError;
        if(!viewing())return LIVE?"Hidden here. Others can still see your look.":"Cosmetics hidden on this device.";
        if(!LIVE)return "Local wardrobe. Changes are saved on this device.";
        if(!Privacy.online())return "Online capes are off. See Right Shift, Controls.";
        if(!ready(game))return verification.isEmpty()?"Checking your account...":verification;
        if(scope==null)return "Your look appears to Gore players on supported servers.";
        if(acknowledged&&failed>0&&!lookupState.isEmpty())return lookupState;
        if(!status.isEmpty())return status;
        if(!selectionReady(game))return "Choose a look for this account.";
        return "Updating your look...";
    }
    public static String wardrobeAction(Minecraft game,GoreCosmetics.Cape item){
        if(item!=GoreCosmetics.cape())return item==GoreCosmetics.Cape.OFF?"Remove":"Equip";
        if(LIVE&&scope!=null&&(!proofDenied.isEmpty()||!selectionReady(game)))return "Re-equip";
        return item==GoreCosmetics.Cape.OFF?"Selected":"Equipped";
    }
    private static UUID self(Minecraft game){
        Session s=game==null?null:game.getSession();
        GameProfile p=s==null?null:s.getProfile();
        return p!=null&&p.getId()!=null&&p.getId().version()==4?p.getId():null;
    }
    public static void equip(Minecraft game,GoreCosmetics.Cape chosen){
        UUID owner=self(game);
        if(GoreCosmeticsHttp.publicEnabled()&&!GoreCosmetics.boundTo(owner)){
            status="Sign in to equip a look.";return;
        }
        if(!GoreCosmetics.select(chosen)){status="Could not save your look.";return;}
        if(!LIVE)return;
        intent++;acknowledged=false;nextClaim=0;proofDenied="";
        if(!GoreCosmeticsHttp.publicEnabled()){
            if(owner==null){status="Sign in to equip a look.";return;}
            String key=PresenceScope.binding(owner,chosen.shareKey());
            try{CapePreferences.write(AUDIENCE,key);Consent.audience=key;}
            catch(IOException|SecurityException ex){status="Could not save this account's look.";return;}
        }
        status=scope==null?"Equipped.":"Updating your look...";
    }
    private static void reset(){
        generation++;intent++;looks.clear();queue.clear();connection=null;world=null;account=null;failed=0;nextLookup=0;lastLookup=0;lookupDenied=false;
        scope=null;nextClaim=0;lookupState="";status="";acknowledged=false;proofDenied="";
    }

    private static boolean trustedRoster(Minecraft game,ClientPlayNetworkHandler net){
        return game!=null&&game.world!=null&&game.player!=null&&net!=null
            &&!game.isIntegratedServerRunning()&&net.getConnection().isConnected()&&!net.getConnection().isLocal()
            &&((EncryptedLink)(Object)net.getConnection()).gore1710$encrypted();
    }
    private static boolean sameWorld(Minecraft game){
        return LIVE&&viewing()&&game.world==world&&game.getSession()==account&&game.getNetworkHandler()==connection
                &&trustedRoster(game,connection);
    }
    public interface EncryptedLink { boolean gore1710$encrypted(); }
    private static UUID id(PlayerEntity player){
        if(player==null)return null;
        GameProfile profile=player.getGameProfile();
        UUID id=profile==null?null:profile.getId();
        return id!=null&&id.version()==4&&id.equals(player.getUuid())?id:null;
    }
    private static String wire(UUID id){return id.toString().replace("-","");}


    private static String roomServer,roomScope;
    private static final Map<UUID,String> tags=new HashMap<>();
    /** Joins the live list as soon as we connect to a server, and shows our own cape there once we are in its world. */
    private static void room(Minecraft game,ClientPlayNetworkHandler net){
        String server=game.getCurrentServerEntry()==null||game.isIntegratedServerRunning()||game.world==null&&!connecting(game)?null:game.getCurrentServerEntry().ip;
        if(!java.util.Objects.equals(server,roomServer)){
            roomServer=server;tags.clear();
            String realm=server==null||!GoreCosmeticsHttp.publicEnabled()?null:PresenceScope.scope(server);
            try{roomScope=realm==null?null:publicRealm(realm);}catch(IOException unavailable){roomScope=null;}
        }
        boolean joined=trustedRoster(game,net)&&GoreCosmetics.boundTo(self(game));
        dev.goreclient.port1710.party.LookRoom.tick(ready(game)&&Privacy.online()?partyPass():null,roomScope,!joined?null:capeShown(game)?GoreCosmetics.cape().shareKey():GoreCosmetics.Cape.OFF.shareKey());
    }
    private static boolean connecting(Minecraft game){return game.screen instanceof net.minecraft.client.gui.screen.menu.multiplayer.ConnectScreen;}
    private static final Look[] LIVE_LOOKS=java.util.Arrays.stream(GoreCosmetics.Cape.values()).map(cape->new Look(cape,0)).toArray(Look[]::new);
    /** The live list knows best. Players on older versions are only in the answers we asked for. */
    private static Look look(UUID id){
        if(id==null||!Privacy.online())return null;
        GoreCosmetics.Cape cape=live(id);
        if(cape!=null)return LIVE_LOOKS[cape.ordinal()];
        Look look=looks.get(id);
        return look!=null&&System.nanoTime()-look.deadline<0?look:null;
    }
    /** From the live list, or null. */
    private static GoreCosmetics.Cape live(UUID id){
        if(roomScope==null||!dev.goreclient.port1710.party.LookRoom.any())return null;
        String tag=tags.get(id);
        if(tag==null){if(tags.size()>4096)tags.clear();tags.put(id,tag=PresenceScope.tag(roomScope,id).substring(0,32));}
        String key=dev.goreclient.port1710.party.LookRoom.cape(tag);
        if(key==null)return null;
        GoreCosmetics.Cape cape=GoreCosmetics.remoteCape(key);
        return cape==null?GoreCosmetics.Cape.OFF:cape;   // a cape from a newer version: the badge only
    }

    public static void tick(Minecraft game){
        if(!LIVE)return;
        ClientPlayNetworkHandler net=game.getNetworkHandler();
        room(game,net);
        if(!trustedRoster(game,net)||game.getCurrentServerEntry()==null){
            if(connection!=null)reset();
            completed=null;published=null;return;
        }
        long now=System.nanoTime();
        if(net!=connection||game.world!=world||game.getSession()!=account){
            boolean same=net==connection&&account==game.getSession();
            long previous=nextClaim;
            String previousDenial=proofDenied;
            String previousScope=scope;
            boolean accepted=acknowledged;
            // A new arena is not a new server: keep the looks we already know.
            Map<UUID,Look> known=new LinkedHashMap<>(looks);
            reset();connection=net;world=game.world;account=game.getSession();
            scope=PresenceScope.scope(game.getCurrentServerEntry().ip);
            same=same&&scope!=null&&scope.equals(previousScope);
            nextClaim=same?previous:now+SECOND;
            if(same)looks.putAll(known);else met.clear();
            if(same&&!previousDenial.isEmpty()){proofDenied=previousDenial;status=proofDenied;}
            if(same&&accepted&&selectionReady(game)){
                acknowledged=true;
                status="Your look is active on this server.";
            }
        }
        if(scope==null){lookupState="Unavailable on this server.";return;}
        Publication operation=published;
        if(operation!=null){
            published=null;
            if(operation.revision==intent){
                status=operation.message;
                acknowledged=operation.success;
                if(operation.upstreamDenied)proofDenied=operation.message;
                nextClaim=now+(operation.success?180L:60L)*SECOND;
            }
        }
        boolean verified=ready(game);
        if(!verified&&wanted())recheck(game,now);
        else if(!wasReady)nextLookup=0;   // Looks asked for before the check finished were refused locally.
        wasReady=verified;
        if(!Privacy.online()){completed=null;status="Online capes are off. See Right Shift, Controls.";return;}
        boolean share=selectionReady(game);
        if(verified&&proofDenied.isEmpty()&&share&&!busy.get()&&(nextClaim==0||now-nextClaim>=0)){
            nextClaim=now+60*SECOND;
            publish(game);
        }
        if(!viewing()){completed=null;return;}
        Lookup result=completed;
        if(result!=null){
            completed=null;
            if(result.generation==generation){
                if(result.result==null){
                    failed=Math.min(3,failed+1);
                    nextLookup=now+(15L<<failed)*SECOND;
                    int code=result.responseCode;
                    lookupDenied=code==401||code==403;
                    // The session may only have run out. Ask again, slowly.
                    if(lookupDenied)nextLookup=now+300L*SECOND;
                    lookupState=lookupDenied?"Cosmetics access refused ("+code+")."
                        :code==429?"Lookup rate limited. Retrying."
                        :code>0?"Lookup failed ("+code+"). Retrying."
                        :"Lookup unavailable. Retrying.";
                }else{
                    failed=0;lookupDenied=false;
                    for(UUID requested:result.requested)looks.remove(requested);
                    for(Map.Entry<UUID,Look> row:result.result.entrySet()){
                        looks.put(row.getKey(),row.getValue());
                    }
                    queue.answered(result.requested,now);
                    lookupState="";
                }
            }
        }
        // Servers drop and re-add tab rows between matches, so only the lease ends a look.
        looks.values().removeIf(look->now-look.deadline>=0);
        while(looks.size()>MAX_LOOKS)looks.remove(looks.keySet().iterator().next());
        if((nextLookup!=0&&now-nextLookup<0)||busy.get())return;
        // At most 12 questions a minute (the service allows 16), usually far fewer.
        nextLookup=now+SECOND;
        if(lastLookup!=0&&now-lastLookup<5*SECOND)return;
        List<UUID> near=new ArrayList<>(),roster=new ArrayList<>();
        UUID own=game.player.getUuid();
        // The 1.7.10 player list has names only. Whoever we have met on this server is still known there after walking away.
        for(Object node:game.world.players){
            UUID id=node instanceof PlayerEntity?id((PlayerEntity)node):null;
            if(id==null||id.equals(own))continue;
            if(live(id)==null)near.add(id);
            met.put(((PlayerEntity)node).getGameProfile().getName(),id);
        }
        for(Object row:net.onlinePlayers){
            UUID id=row instanceof PlayerInfo?met.get(((PlayerInfo)row).name):null;
            if(id!=null&&live(id)==null)roster.add(id);
        }
        List<UUID> batch=queue.next(now,near,looks.keySet(),roster);
        if(batch.isEmpty()||!queue.hurry()&&lastLookup!=0&&now-lastLookup<12*SECOND)return;
        if(!busy.compareAndSet(false,true))return;
        lastLookup=now;
        final int captured=generation;
        final LaunchGrant lookupGrant=grant;
        final String realm=scope;
        IO.execute(()->{
            Map<UUID,Look> rows=null;
            int responseCode=0;
            try{
                if(GoreCosmeticsHttp.publicEnabled()&&(lookupGrant==null||lookupGrant!=grant||
                        !ready(game)||captured!=generation))return;
                rows=pull(batch,realm,lookupGrant);
            }
            catch(GoreCosmeticsHttp.Refused refused){responseCode=refused.code;}
            catch(IOException|RuntimeException ignored){/* No identity data in logs. */}
            finally{completed=new Lookup(captured,batch,rows,responseCode);busy.set(false);}
        });
    }

    private static Map<UUID,Look> pull(List<UUID> batch,String realm,LaunchGrant lookupGrant)throws IOException{
        realm=publicRealm(realm);
        JsonArray tags=new JsonArray();Map<String,UUID> wanted=new HashMap<>();
        for(UUID id:batch){String key=PresenceScope.tag(realm,id);wanted.put(key,id);tags.add(new com.google.gson.JsonPrimitive(key));}
        JsonObject request;
        if(GoreCosmeticsHttp.publicEnabled())request=publicRequest("lookup",lookupGrant,realm,tags);
        else{request=new JsonObject();request.add("tags",tags);}
        long start=System.nanoTime();
        JsonObject result=GoreCosmeticsHttp.post("lookup",request);
        JsonElement found=result.get("looks");
        if(found==null||!found.isJsonArray()||found.getAsJsonArray().size()>batch.size())throw new IOException("Invalid cosmetics roster");
        Map<UUID,Look> resultRows=new HashMap<>();
        for(JsonElement row:found.getAsJsonArray()){
            if(!row.isJsonObject())throw new IOException("Invalid cosmetics entry");
            JsonObject value=row.getAsJsonObject();
            UUID id=wanted.remove(GoreCosmeticsHttp.text(value,"tag","[0-9a-f]{64}"));
            // A cape from a newer Gore version must not cost everybody else theirs. That player keeps the badge.
            GoreCosmetics.Cape cape=GoreCosmetics.remoteCape(GoreCosmeticsHttp.text(value,"cape","[a-z]{1,20}"));
            if(cape==null)cape=GoreCosmetics.Cape.OFF;
            JsonElement ttl=value.get("seconds");
            if(id==null||ttl==null||!ttl.isJsonPrimitive()||!ttl.getAsJsonPrimitive().isNumber()
                    ||!ttl.getAsString().matches("[1-9][0-9]{0,2}")||ttl.getAsInt()>300)
                throw new IOException("Unrequested cosmetics entry");
            resultRows.put(id,new Look(cape,start+ttl.getAsInt()*SECOND));
        }
        return resultRows;
    }

    /** "Show Cape" is about your own cape. Viewers cannot rely on the flag the server passes on, see LocalWardrobe. */
    private static boolean capeShown(Minecraft game){return game.options==null||game.options.showCape;}
    private static void publish(Minecraft game){
        acknowledged=false;
        if(!LIVE)return;
        // A badge-only look uses share=true with cape=off. The display toggle never revokes it.
        if(game.world==null||game.player==null){status="Join a world with your Java account first.";return;}
        Session session=game.getSession();
        GameProfile profile=session==null?null:session.getProfile();
        if(profile==null||profile.getId()==null||profile.getId().version()!=4||profile.getName()==null
                ||!profile.getName().matches("[A-Za-z0-9_]{3,16}")){
            status="A signed-in Minecraft Java account is required.";return;
        }
        if(!busy.compareAndSet(false,true)){status="Cosmetics is busy. Try again in a moment.";return;}
        final String cape=capeShown(game)?GoreCosmetics.cape().shareKey():GoreCosmetics.Cape.OFF.shareKey();
        final int revision=intent;
        final LaunchGrant publicationGrant=grant;
        final String realm=scope;
        status="Updating your look...";
        IO.execute(()->{
            boolean success=false,upstreamDenied=false;
            String stage="Challenge",message="Challenge failed. Retrying.";
            try{
                if(publicationGrant==null||publicationGrant!=grant||!ready(game)||session!=game.getSession())return;
                String routeRealm=publicRealm(realm);
                JsonObject ask=GoreCosmeticsHttp.publicEnabled()?publicRequest("challenge",publicationGrant,routeRealm,null):new JsonObject();
                JsonObject issued=GoreCosmeticsHttp.post("challenge",ask);
                String ticket=GoreCosmeticsHttp.text(issued,"ticket","[0-9a-f]{64}");
                if(revision!=intent||!Privacy.online())return;
                stage="Verification";message="Verification unavailable. Retrying.";
                String id=wire(profile.getId());
                if(publicationGrant==null||publicationGrant!=grant||!ready(game)||session!=game.getSession())return;
                JsonObject request=signedRequest(publicationGrant,id,ticket,routeRealm,cape,true);
                stage="Claim";message="Claim failed. Retrying.";
                request.addProperty("ticket",ticket);request.addProperty("share",true);request.addProperty("cape",cape);
                if(revision!=intent)return;
                request.addProperty("scope",routeRealm);
                JsonObject confirmed=GoreCosmeticsHttp.post("claim",request);
                message="Claim: invalid confirmation. Retrying.";
                JsonElement active=confirmed.get("shared");
                JsonElement seconds=confirmed.get("seconds");
                if(wire(profile.getId()).equals(GoreCosmeticsHttp.text(confirmed,"id","[0-9a-f]{32}"))
                        &&seconds!=null&&seconds.isJsonPrimitive()&&seconds.getAsJsonPrimitive().isNumber()
                        &&"300".equals(seconds.getAsString())
                        &&active!=null&&active.isJsonPrimitive()&&active.getAsJsonPrimitive().isBoolean()&&active.getAsBoolean()){
                    success=true;
                    message="Your look is active on this server.";
                }
            }catch(GoreCosmeticsHttp.Refused refused){
                upstreamDenied=refused.code==401||refused.code==403||refused.code==404||refused.code==501||GoreCosmeticsHttp.upstreamDenied(refused.code);
                if(upstreamDenied){
                    message="Verification denied ("+refused.code+"). Re-equip to retry.";
                }else message=GoreCosmeticsHttp.reason(stage,refused.code);
            }catch(java.net.SocketTimeoutException timeout){
                message=stage+": timed out. Retrying.";
            }catch(javax.net.ssl.SSLException tls){
                message=stage+": secure connection failed. Retrying.";
            }catch(IOException|RuntimeException ignored){
                // Do not log account information, exceptions, upstream bodies, or request parameters.
            }finally{published=new Publication(revision,message,success,upstreamDenied);busy.set(false);}
        });
    }

    private static Look find(Minecraft game,PlayerEntity actor){
        if(game==null||!sameWorld(game)||actor==null||actor==game.player||actor.world!=game.world
                ||actor.isInvisible()||actor.isInvisibleTo(game.player))return null;
        return look(id(actor));
    }
    public static boolean badge(Minecraft game,PlayerEntity actor){return find(game,actor)!=null;}
    /** Servers put colours, ranks or a made-up name in the row. Then the player is looked for in what the row shows. */
    public static boolean tabBadge(Minecraft game,String name,String shown){
        if(!viewing()||game==null||game.player==null)return false;
        if(tabBadge(game,name))return true;
        for(String word:tabWords(shown))if(!word.equals(name)&&(word.equals(game.player.getGameProfile().getName())||met.containsKey(word))&&tabBadge(game,word))return true;
        return false;
    }
    static String[] tabWords(String shown){
        return shown==null?new String[0]:shown.replaceAll("(?i)\u00a7[0-9a-fk-or]","").replaceAll("^[^A-Za-z0-9_]+","").split("[^A-Za-z0-9_]+");
    }
    // Only called from the pinned vanilla Tab name draw, with its exact row name.
    public static boolean tabBadge(Minecraft game,String name){
        if(!viewing()||game==null||game.player==null||game.world==null||name==null||name.isEmpty()||name.length()>16)return false;
        PlayerEntity actor=game.world.getPlayer(name);
        if(actor!=null)return actor.getGameProfile()!=null&&name.equals(actor.getGameProfile().getName())
                &&(actor==game.player||find(game,actor)!=null);
        return sameWorld(game)&&look(met.get(name))!=null;   // listed, but not around here
    }
    public static Identifier cape(Minecraft game,PlayerEntity actor){
        Look look=find(game,actor);
        return look==null?null:GoreCosmetics.texture(look.cape);
    }
}


