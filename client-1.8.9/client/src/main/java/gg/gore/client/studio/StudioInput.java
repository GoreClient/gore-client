package gg.gore.client.studio;

import gg.gore.client.gui.StudioScreen;
import gg.gore.client.studio.StudioConfig.Mod;
import java.util.Properties;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

public final class StudioInput {
    public enum Action {
        STUDIO("Open studio / edit HUD",Keyboard.KEY_RSHIFT),
        ZOOM("Zoom",Keyboard.KEY_C),
        SECOND_ZOOM("Hold second zoom",0),
        LOOK("Freelook",Keyboard.KEY_LMENU),
        WAYPOINT("New waypoint",Keyboard.KEY_B),
        EARLIER("Sky back one hour",0),LATER("Sky forward one hour",0),
        TOGGLE_CHAT("Toggle Chat",0),TOGGLE_SCOREBOARD("Toggle Scoreboard",0),
        PING("Party ping",-98 /* middle mouse */),PARTY("Open party",Keyboard.KEY_P),MARK("Mark teammate",Keyboard.KEY_N),
        CLIP("Save a clip",Keyboard.KEY_F9),RECORD("Start / stop recording",Keyboard.KEY_F10),
        PAUSE_RECORD("Pause recording",0),MARK_MOMENT("Mark this moment",Keyboard.KEY_F7),
        MEDIA_PLAY("Play / pause music",0),MEDIA_NEXT("Next song",0),MEDIA_PREVIOUS("Previous song",0);
        public final String title;
        public final int defaultKey;
        public int key;
        private boolean pressed;
        Action(String title,int key){this.title=title;this.defaultKey=key;this.key=key;}
        public String keyName(){
            if(key==0)return "Unbound";
            if(key<0)return "Mouse "+(key+101);
            String name=Keyboard.getKeyName(key);
            return name==null?"Unknown":name;
        }
    }
    private static final Action[] actions=Action.values();
    public static boolean sprint, zoom, freelook;
    private static final class Latch {   // made on first use, after the game folder is known
        static final SprintLatch SPRINT=new SprintLatch(java.nio.file.Paths.get("config","gore-toggle-sprint.txt"),
            java.util.concurrent.Executors.newSingleThreadExecutor(task->{
                Thread worker=new Thread(task,"Gore sprint choice");worker.setDaemon(true);return worker;
            }));
    }
    private static int skyOffset;
    public static int skyOffset(){return skyOffset;}
    private static final ZoomCamera lens=new ZoomCamera();

    private static void resetZoom(){lens.cancel();zoom=false;}
    private static boolean zoomPlayable(Minecraft game){
        return Mod.ZOOM.enabled && game.options!=null && game.world!=null && world==game.world && game.player!=null
            && game.focused && game.screen==null && org.lwjgl.opengl.Display.isActive();
    }
    public static float magnification(){return gg.gore.client.clips.Replay.zoom(lens.factor());}
    public static float aimScale(){return lens.sensitivity(Mod.ZOOM.get(1)==1,Mod.ZOOM.get(7));}
    public static int wheel(Minecraft game,int delta){
        if(gg.gore.client.party.Pings.wheel(delta))return 0;
        if(delta!=0 && lens.primaryActive()){
            if(!zoomPlayable(game))resetZoom();
            else if(lens.bindings(Action.ZOOM.key,Action.SECOND_ZOOM.key,Mod.ZOOM.get(2)==1)){
                zoom=false;
            }else if(!game.player.isSpectator() && Mod.ZOOM.get(5)>0){
                boolean held=down(Action.ZOOM.key);
                boolean toggleOff=(held && !Action.ZOOM.pressed);
                if(lens.routeWheel(delta,Mod.ZOOM.get(5),held,toggleOff,down(Action.SECOND_ZOOM.key)))return 0;
            }
        }
        if(delta==0||!Mod.SCROLL.enabled||game.player==null||game.screen!=null||!game.focused
                ||game.player.isSpectator())return delta;
        if(Mod.SCROLL.get(0)==1)delta=-delta;
        int slot=game.player.inventory.selectedSlot;
        if(Mod.SCROLL.get(1)==1&&(delta>0&&slot==0||delta<0&&slot==8))return 0;
        return delta;
    }
    private static final FreelookCamera freeCamera = new FreelookCamera();
    private static Object world;
    public static boolean rawSupported=true;

    public static void load(){
        SecondKeys.load();
        fresh.clear();
        for(Action a:actions){
            a.key=StudioConfig.readInt("keys."+a.name(),a.defaultKey,-100,255);
            if(a.key!=0 && a.key==a.defaultKey && StudioConfig.unsavedKey("keys."+a.name()))fresh.add(a);
        }
    }
    public static void save(Properties values){
        for(Action a:actions)values.setProperty("keys."+a.name(),Integer.toString(a.key));
        SecondKeys.save(values);
    }
    /** Gore's own start keys give way to keys the player already has in Minecraft. Once, for keys that were never saved. */
    private static final java.util.EnumSet<Action> fresh=java.util.EnumSet.noneOf(Action.class);
    private static void settle(Minecraft game){
        if(fresh.isEmpty()||game.options.keyBindings==null)return;
        for(Action a:fresh)if(a!=Action.STUDIO && shares(game,a.key)!=null)a.key=0;
        fresh.clear();
    }
    /** What Minecraft does with this key, or null. Both happen then. Pick block is left out: a ping in a party replaces it. */
    public static String shares(Minecraft game,int key){
        if(key==0||game.options==null||game.options.keyBindings==null)return null;
        for(KeyBinding b:game.options.keyBindings)if(b!=game.options.pickItemKey && SecondKeys.matches(b,key))
            return net.minecraft.client.resource.language.I18n.translate(b.getName());
        return null;
    }
    /** The buttons for hitting and placing are never given away: one click beside the button would already do it. */
    public static boolean refuses(Minecraft game,int key){return key==-100||key==-99;}
    /** The new key always works. Another action of Gore that had it loses it, and is returned. */
    public static String assign(Action action,int key){
        String lost=null;
        if(key!=0)for(Action a:actions)if(a!=action && a.key==key){
            a.key=0;lost=lost==null?a.title:lost+" and "+a.title;
        }
        action.key=key;fresh.remove(action);
        return lost;
    }
    private static boolean macKeys;
    /** The usual way to fill the screen on a Mac, where F11 belongs to the system: Control, Command and F. */
    private static void macFullscreen(Minecraft game){
        if(!gg.gore.menu.PackFolders.MAC)return;
        boolean now=down(Keyboard.KEY_F)&&(down(Keyboard.KEY_LCONTROL)||down(Keyboard.KEY_RCONTROL))&&(down(Keyboard.KEY_LMETA)||down(Keyboard.KEY_RMETA));
        if(now&&!macKeys)game.toggleFullscreen();
        macKeys=now;
    }
    private static final HudVisibility hudVisibility=new HudVisibility();

    public static void suspendHudVisibility(){hudVisibility.suspend();}

    // Observe after vanilla has handled chat, inventory and other screen transitions.
    public static void tickHudVisibility(Minecraft game){
        int chat=Action.TOGGLE_CHAT.key,sidebar=Action.TOGGLE_SCOREBOARD.key;
        boolean playable=(chat!=0||sidebar!=0) && game.world!=null && game.player!=null
                && game.options!=null && game.focused && game.screen==null && org.lwjgl.opengl.Display.isActive();
        hudVisibility.sample(game.world,playable,chat,playable&&down(chat),sidebar,playable&&down(sidebar));
    }

    public static boolean hideChatHud(){
        return Action.TOGGLE_CHAT.key!=0 && !hudVisibility.showChat(false) || gg.gore.client.clips.Replay.hides(gg.gore.client.clips.Project.CHAT);
    }

    public static boolean showScoreboardHud(){
        return (Action.TOGGLE_SCOREBOARD.key==0 || hudVisibility.showSidebar()) && !gg.gore.client.clips.Replay.hides(gg.gore.client.clips.Project.BOARD);
    }

    // Called once after vanilla has locked the mouse and closed the last screen.
    // Restore levels only. KeyBinding.click would queue attacks, drops or menu actions.
    public static void resumeHeldKeys(Minecraft game) {
        if (!Mod.MODERN_KEYBINDS.enabled || !game.focused || game.screen != null
                || game.world == null || game.player == null || game.options == null
                || !Keyboard.isCreated()) return;
        for (KeyBinding binding : game.options.keyBindings) {
            int code = binding.getKeyCode();
            // Negative codes are mouse buttons. A click dismissing a screen must stay in the UI.
            if (code > 0 && code < Keyboard.KEYBOARD_SIZE) {
                KeyBinding.set(code, Keyboard.isKeyDown(code));
            }
            int second = SecondKeys.of(binding);
            if (second > 0 && second < Keyboard.KEYBOARD_SIZE && Keyboard.isKeyDown(second)) KeyBinding.set(second, true);
        }
    }

    private static boolean down(int key){
        return key>0 && Keyboard.isCreated() && Keyboard.isKeyDown(key)
            || key<0 && Mouse.isCreated() && key>=-100 && key+100<Mouse.getButtonCount() && Mouse.isButtonDown(key+100);
    }
    public static void tick(Minecraft game){
        DiscordPresence.playing(game.world!=null && game.player!=null);
        gg.gore.client.hud.HudOverlay.trackSession(game);
        if(game.options==null){resetZoom();return;}
        settle(game);
        macFullscreen(game);
        if(Mod.ZOOM.enabled && lens.bindings(Action.ZOOM.key,Action.SECOND_ZOOM.key,Mod.ZOOM.get(2)==1)){
            zoom=false;
        }
        if(world!=game.world){world=game.world;skyOffset=0;freelook=false;resetZoom();freeCamera.hold(null,0,0);}
        boolean play=game.world!=null && game.player!=null && game.focused && game.screen==null && org.lwjgl.opengl.Display.isActive();
        if(!Mod.TIME.enabled||game.world==null)skyOffset=0;
        boolean zoomEdge=false;
        sprint=Latch.SPRINT.frame(Mod.SPRINT.enabled,play,(down(game.options.sprintKey.getKeyCode())||down(SecondKeys.of(game.options.sprintKey))));
        for(Action a:actions){
            boolean enabled=a==Action.STUDIO || (a==Action.EARLIER||a==Action.LATER)&&Mod.TIME.enabled || a==Action.WAYPOINT&&Mod.WAYPOINTS.enabled
                || (a==Action.ZOOM||a==Action.SECOND_ZOOM)&&Mod.ZOOM.enabled || a==Action.LOOK&&Mod.FREELOOK.enabled
                || a==Action.PING&&Mod.PING.enabled || a==Action.PARTY&&Mod.PARTY.enabled || a==Action.MARK&&Mod.TEAM_TAGGER.enabled
                || (a==Action.CLIP||a==Action.RECORD||a==Action.PAUSE_RECORD||a==Action.MARK_MOMENT)&&Mod.CLIPS.enabled
                || a.ordinal()>=Action.MEDIA_PLAY.ordinal()&&gg.gore.client.hud.HudProfiles.get().enabled(gg.gore.client.hud.HudProfiles.Widget.MEDIA);
            boolean current=enabled && down(a.key);
            boolean edge=current && !a.pressed;
            a.pressed=current;
            switch(a){
                case STUDIO:
                    if(play && edge){game.openScreen(new StudioScreen(null,true));play=false;}
                    else if(edge && game.screen instanceof StudioScreen){
                        ((StudioScreen)game.screen).closeFromKey();
                    }
                    break;
                case WAYPOINT:
                    if(play && edge){game.openScreen(StudioScreen.newWaypoint(null));play=false;}
                    break;
                case EARLIER:case LATER:
                    if(play&&edge)skyOffset=Math.floorMod(skyOffset+(a==Action.EARLIER?-1:1),24);
                    break;
                case PING: gg.gore.client.party.Pings.key(game,play,current,edge);break;
                case PARTY:
                    if(play&&edge){game.openScreen(StudioScreen.people(null,true));play=false;}
                    break;
                case MARK:
                    if(play&&edge)gg.gore.client.party.TeamTagger.toggle(game);
                    break;
                case CLIP: if(play&&edge)gg.gore.client.clips.Moment.clip(game);break;
                case RECORD: if(play&&edge)gg.gore.client.clips.Moment.record(game);break;
                case PAUSE_RECORD: if(play&&edge)gg.gore.client.clips.Moment.pause(game);break;
                case MARK_MOMENT: if(play&&edge)gg.gore.client.clips.Moment.mark(game);break;
                case MEDIA_PLAY: if(play&&edge)gg.gore.client.hud.media.MediaWatcher.toggle();break;
                case MEDIA_NEXT: if(play&&edge)gg.gore.client.hud.media.MediaWatcher.next();break;
                case MEDIA_PREVIOUS: if(play&&edge)gg.gore.client.hud.media.MediaWatcher.previous();break;
                case ZOOM: zoomEdge=edge;break;
                case SECOND_ZOOM: break;
                case LOOK:
                    freelook=play && Mod.FREELOOK.enabled && game.getCamera()==game.player
                        && (Mod.FREELOOK.get(2)==1?freelook^edge:current);
                    if(freelook)freeCamera.hold(game.player,game.player.yaw,game.player.pitch);
                    else freeCamera.hold(null,0,0);
                    break;
            }
        }
        if(!play||!Mod.ZOOM.enabled)resetZoom();
        else lens.frame(System.nanoTime(),Action.ZOOM.pressed,zoomEdge,Mod.ZOOM.get(2)==1,
            Action.SECOND_ZOOM.pressed,Mod.ZOOM.get(0),Mod.ZOOM.get(8),Mod.ZOOM.get(6)==1,
            StudioConfig.reducedMotion?0:Mod.ZOOM.get(3),StudioConfig.reducedMotion?0:Mod.ZOOM.get(4));
        zoom=lens.active()||lens.factor()!=1;
    }
    private static boolean usingFreelook(Minecraft game) {
        return freelook && freeCamera.heldBy(game.player) && world==game.world && game.player!=null && game.player==game.getCamera()
            && game.focused && game.screen==null && Mod.FREELOOK.enabled && (Mod.FREELOOK.get(2)==1||down(Action.LOOK.key))
            && org.lwjgl.opengl.Display.isActive();
    }
    public static boolean look(Minecraft game,Entity player,float dx,float dy){
        return usingFreelook(game) && freeCamera.move(player,dx,dy,Mod.FREELOOK.get(0)*.0015f);
    }
    public static boolean isFreelookView(Entity view){return freeCamera.isView(view);}
    public static float cameraYaw(Entity view,float vanilla){return freeCamera.yaw(view,vanilla);}
    public static float cameraPitch(Entity view,float vanilla){return freeCamera.pitch(view,vanilla);}

    private static void world(GameRenderer renderer,Minecraft game,float delta,long time){
        gg.gore.client.performance.WorldScale.begin(game);
        try{renderer.renderWorld(delta,time);}
        finally{gg.gore.client.performance.WorldScale.end(game);}
    }
    public static void renderWorld(GameRenderer renderer,Minecraft game,float delta,long time){
        // Post effects expect the plain world; sky packs use blend modes the in-place vignette cannot follow.
        gg.gore.client.performance.WorldShade.allow(!gg.gore.client.performance.WorldScale.wanted(game) && !MotionTrail.readsWorld() && !gg.gore.sky.PackSky.active());
        if(!usingFreelook(game)){
            world(renderer,game,delta,time);
            MotionTrail.apply(game);
            return;
        }
        Object previous=freeCamera.enterRender(game.player);
        int view=game.options.perspective;
        try{
            game.options.perspective=Mod.FREELOOK.get(1)==1?2:1;
            world(renderer,game,delta,time);
            MotionTrail.apply(game);
        }finally{
            game.options.perspective=view;
            freeCamera.exitRender(previous);
        }
    }
    public static void applyRaw(){
        try {
            Class<?> surface=Class.forName("pl.tomgirl.pylon.window.DisplaySdl");
            Object window=surface.getMethod("instance").invoke(null);
            surface.getMethod("setRawInput",boolean.class).invoke(window,Mod.RAW.enabled && Mod.RAW.get(0)==0);
            rawSupported=true;
        }catch(ReflectiveOperationException|LinkageError e){rawSupported=false;}
    }
    private StudioInput(){}
}
