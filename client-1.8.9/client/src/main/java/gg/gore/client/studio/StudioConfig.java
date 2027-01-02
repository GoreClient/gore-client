package gg.gore.client.studio;

import gg.gore.client.hud.HudProfiles.Widget;
import gg.gore.client.performance.RenderOptions;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

public final class StudioConfig {
    public static final int WHITE = 0xfff3f0e7, MINT = 0xffa9edcb, GOLD = 0xfff4b76b, BLUE = 0xffa6caff, RED = 0xfffc878c;
    public static final int[] COLORS = {WHITE, MINT, GOLD, BLUE, RED, 0xff202329};
    private static final Path FILE = Paths.get("config", "gore-studio.properties");
    private static StudioSettingsFile.Version disk;
    private static Properties saved;
    private static String readWarning="",saveWarning="";
    public static boolean left;
    public static boolean reducedMotion;
    /** The scratched letters of the first main menu in all of Gore's menus. */
    public static boolean goreFont;
    /** The look of Gore's menus: 0 Gore, 1 Sun mode, 2 Hannah mode. The last two have no blood, and each keeps its own color. */
    public static int menuTheme;
    public static final int SUN_COLOR=0xffd8b56c,HANNAH_COLOR=0xffd38aa0;
    public static int sunColor=SUN_COLOR,hannahColor=HANNAH_COLOR;
    public static int menuColor(int theme){return theme==1?sunColor:hannahColor;}
    public static boolean discordPresence=true;
    public static float frameDelta;
    public static String error = "";

    public static final int CHAT_INFINITE=10;

    public enum Mod {
        HURT("Hurt camera", "Camera", "Scale the impact tilt.", field("Strength", 0, 100, 0, 5)),
        FOV("FOV effects", "Camera", "Tune sprint, potion and bow effects.", field("Base FOV", 30, 110, 70, 1),
            field("Dynamic effects", 0, 200, 100, 5), field("Sprint", 0, 200, 100, 5),
            field("Speed", 0, 200, 100, 5), field("Slowness", 0, 200, 100, 5), field("Bow", 0, 200, 100, 5)),
        ZOOM("Zoom", "Camera", "Scroll while zoomed. Wheel step Off keeps normal hotbar scrolling.", field("Zoom level", 2, 20, 4, 1),
            field("Steady aim", 0, 1, 1, 1), field("Toggle zoom",0,1,0,1),
            field("Zoom in",0,500,140,10),field("Zoom out",0,500,110,10),
            field("Wheel step",0,5,1,1),field("Keep wheel level",0,1,0,1),
            field("Zoom sensitivity",10,200,100,5),field("Second level",2,20,8,1)),
        FREELOOK("Freelook", "Camera", "Look around without turning your player.", field("Sensitivity", 10, 200, 100, 5), field("Front view", 0, 1, 0, 1),field("Toggle freelook",0,1,0,1)),
        RAW("Raw mouse", "Controls", "Ignores the mouse speed and acceleration set in Windows.", field("Keep Windows acceleration", 0, 1, 0, 1)),
        SPRINT("Toggle sprint", "Controls", "Tap the sprint key to keep sprinting. Stays on between worlds and restarts."),
        CHUNK_FADE("Chunk Fade", "Visual", "Fade distant terrain in from fog."),
        BRIGHT("Fullbright", "Visual", "Client lighting only.", field("Intensity", 1, 16, 12, 1)),
        TIME("Time changer", "Visual", "Set your sky locally. Moon 0 follows the world, 1 is full and 5 is new.",
            field("Hour",0,23,12,1),field("Clock mode",0,2,0,1),field("Minute",0,59,0,1),
            field("Day speed",5,500,100,5),field("Moon phase",0,8,0,1)),
        HITBOX("Hitboxes", "Visual", "Style visible entities and select which kinds to show.",
            color("Outline color", 0xffffffff), field("Opacity", 5, 100, 100, 5),
            field("Line width", 1, 4, 1, 1), field("Eye level", 0, 1, 1, 1), color("Eye color", 0xffff4040),
            field("Look line", 0, 1, 1, 1), color("Look color", 0xff478aff),
            field("Players", 0, 1, 1, 1), field("Self", 0, 1, 1, 1), field("Zombies", 0, 1, 1, 1),
            field("Other monsters", 0, 1, 1, 1), field("Other mobs", 0, 1, 1, 1),
            field("Arrows", 0, 1, 1, 1), field("Dropped bows", 0, 1, 1, 1),
            field("Fireballs", 0, 1, 1, 1), field("Wither skulls", 0, 1, 1, 1),
            field("Other projectiles", 0, 1, 1, 1), field("Armor stands", 0, 1, 1, 1),
            field("Frames and art", 0, 1, 1, 1), field("Other drops", 0, 1, 1, 1),
            field("XP orbs", 0, 1, 1, 1), field("Other entities", 0, 1, 1, 1),
            field("Outline", 0, 1, 1, 1), field("Fill opacity", 0, 100, 0, 5), color("Fill color", 0xffffffff),
            field("Accurate size", 0, 1, 1, 1)),
        CROSSHAIR("Crosshair", "Visual", "Choose a shape or draw a custom pattern.", field("Preset", 0, 22, 0, 1), field("Size", 2, 18, 5, 1), field("Thickness", 1, 4, 1, 1), field("Gap", 0, 8, 2, 1), field("Opacity", 10, 100, 100, 5), color("Color", 1), field("Outline", 0, 1, 1, 1), field("Center dot", 0, 1, 0, 1), field("Vanilla blending", 0, 1, 0, 1),
            color("Outline color",0xff000000),field("Outline width",1,4,1,1),field("Outline opacity",0,100,85,5),
            field("Target colors",0,1,0,1),color("Player target",0xffff334d),color("Entity target",0xffffbb55),
            color("Block target",0xff76d8ff),field("Hide in third person",0,1,0,1),
            field("Hide in debug",0,1,0,1),field("Hide with bow",0,1,0,1)),
        CHAT("Chat", "Interface", "Press Ctrl+F in chat to find and copy messages.", field("Panel opacity", 0, 100, 50, 5), color("Tint", 5), field("Message lifetime", 2, 30, 10, 1), field("Text shadow", 0, 1, 1, 1), color("Base text", 0xffffffff),
            field("Hide blank lines",0,1,0,1),field("Group repeats",0,1,0,1),
            field("Group window",1,60,5,1),field("History lines",100,2000,100,50),field("Chat search",0,1,1,1),field("Infinite Chat",0,1,0,1)),
        BOARD("Scoreboard", "Interface", "Move, scale and recolor the sidebar.", field("Scale", 50, 150, 100, 5), field("Offset X", -150, 150, 0, 5), field("Offset Y", -150, 150, 0, 5), field("Panel opacity", 0, 100, 32, 5), field("Hide scores", 0, 1, 0, 1), color("Tint", 5), field("Show title", 0, 1, 1, 1), field("Text shadow", 0, 1, 0, 1), color("Base text", 0xffffffff)),
        TAB("Player list", "Interface", "Style the player list shown on Tab.", field("Scale", 50, 120, 100, 5), field("Panel opacity", 0, 100, 45, 5), color("Tint", 5), field("Numeric ping", 0, 1, 0, 1), field("Show ping", 0, 1, 1, 1), field("Show player heads", 0, 1, 1, 1), field("Show header", 0, 1, 1, 1), field("Show footer", 0, 1, 1, 1), field("Text shadow", 0, 1, 1, 1), color("Base text", 0xffffffff)),
        BLUR("Motion blur", "Visual", "Smooth out fast movement. Trail leaves a soft trail of the last frames, Camera blurs the world when you turn.", field("Strength", 5, 180, 40, 5), field("Type", 0, 2, 0, 1)),
        WAYPOINTS("Waypoints", "World", "Save local coordinates for this world or server.", color("Color", 1)),
        ANIMATIONS("1.7 Animations", "Visual", "Bring back 1.7 item poses, swings, blocking and sneaking. Based on OverflowAnimations.",
            field("Block-hitting", 0, 1, 1, 1), field("Swing while using", 0, 1, 1, 1),
            field("Old bow draw", 0, 1, 1, 1), field("Old sneak camera", 0, 1, 1, 1),
            field("Old food / drink pose", 0, 1, 1, 1), field("Old fishing rod", 0, 1, 1, 1),
            field("Equip motion",0,150,100,5),field("Swing rotation",0,150,100,5),
            field("Sneak easing",0,95,40,5), field("Always Swing", 0, 1, 1, 1),
            field("Old item positions", 0, 1, 1, 1), field("Old third-person poses", 0, 1, 1, 1),
            field("Red armor when hurt", 0, 1, 1, 1), field("Old item switching", 0, 1, 1, 1),
            field("Swing at air while using", 0, 1, 0, 1), field("Use items while mining", 0, 1, 0, 1)),
        OPTIFINE_CAPES("OptiFine capes","Visual","See the OptiFine capes of other players, and your own. They come from OptiFine's server by player name."),
        CAPE_MOTION("Cape motion","Visual","Change how capes move on your screen.",
            field("Base tilt",0,45,6,1),field("Movement",0,175,100,5),
            field("Side sway",0,175,100,5),field("Wind",0,100,0,5),
            field("Wind speed",10,250,100,5),field("Own cape only",0,1,1,1),
            field("Show other capes",0,1,1,1)),
        NAMETAGS("Nametags", "Interface", "Style visible names and the Gore logo beside them.",
            color("Text color", 0xffffffff), field("Gore logo size", 8, 16, 12, 1),
            field("Tag scale",60,180,100,5),field("Tag height",-10,24,0,1),
            color("Background color",0xff000000),field("Background opacity",0,100,25,5),
            field("Side padding",0,12,1,1),field("Vertical padding",0,8,1,1),
            field("Corner radius",0,10,0,1),field("Show own name",0,1,1,1),
            field("Show Gore badges",0,1,1,1),field("Text shadow",0,1,0,1)),
        BLOCK_HIGHLIGHT("Block highlight", "Visual", "Style the block you are pointing at.",
            color("Outline color", 0xffdc3348), field("Outline opacity", 0, 100, 90, 5),
            field("Line width", 1, 4, 2, 1), color("Fill color", 0xffb20c2d), field("Fill opacity", 0, 100, 15, 5),
            field("Expansion",0,50,0,1),field("Outer stroke",0,1,0,1),color("Outer color",0xff120811),
            field("Outer width",1,6,2,1),field("Pulse speed",0,40,0,1)),
        DAMAGE_TINT("Damage tint", "Visual", "Change the hurt flash on living models.",
            color("Tint color", 0xffff354d), field("Opacity", 0, 100, 45, 5),
            field("Fade out", 0, 1, 1, 1), field("Fade on death", 0, 1, 0, 1),
            field("Players", 0, 1, 1, 1), field("Other living entities", 0, 1, 1, 1),
            field("Fade duration",50,500,500,25),field("Blocking tint",0,1,0,1),
            color("Blocking color",0xff68a6ff),field("Death tint",0,1,0,1),color("Death color",0xff9d001c)),
        GLINT_COLOR("Enchantment glint", "Visual", "Recolor enchanted items and worn armor.",
            color("Glint color", 0xffde203d), field("Intensity", 0, 100, 100, 5),
            field("Items", 0, 1, 1, 1), field("Armor", 0, 1, 1, 1),
            field("Split item strokes", 0, 1, 0, 1), color("Second stroke color", 0xffff7554)),
        WEATHER("Weather", "Visual", "Set local rain, snow and storm intensity. Zero clears the sky.",
            field("Precipitation", 0, 100, 0, 5), field("Thunder", 0, 100, 0, 5)),
        PARTICLE_STYLE("Particles", "Visual", "Choose a group to adjust its amount, size, fade and color.",particleFields()),
        WORLD_COLOR("Color grading", "Visual", "Pick a look or set the colors of the world yourself. The HUD stays as it is.",
            field("Saturation", -100, 500, 120, 5),field("Hue rotation",-180,180,0,1),
            field("Contrast",0,200,100,5),field("Exposure",-50,50,0,1),
            field("Brightness",0,200,100,5),field("Gamma",50,200,100,5),
            field("Temperature",-100,100,0,5),field("Tint",-100,100,0,5),field("Vibrance",-100,100,0,5),
            field("Highlights",-100,100,0,5),field("Shadows",-100,100,0,5),field("Fade",0,100,0,5)),
        VANILLA_HUD("Vanilla HUD","Interface","Move all status icons together or adjust individual rows.",vanillaHudFields()),
        ITEM_POSE("Item positions","Visual","Adjust each first-person item group separately. Maps keep their own pose.",itemPoseFields()),
        ENCHANT_LEVELS("Numeric enchantments","Interface","Show enchantment levels as numbers.",
            field("Hide level one",0,1,0,1),field("Use parentheses",0,1,0,1)),
        NIGHT_VISION("Night vision","Visual","Control the potion effect and its final pulse.",
            field("Effect strength",0,100,100,5),field("Steady brightness",0,1,1,1)),
        VIGNETTE("Vignette", "Visual", "Darken the screen edges on Fast or Fancy graphics.",
            field("Minimum strength",0,100,25,5)),
        OVERLAYS("First-person overlays","Visual","Adjust fire height, opacity and first-person effects.",
            field("Show fire",0,1,1,1),field("Show underwater tint",0,1,1,1),
            field("Show in-block tint",0,1,1,1),field("Show empty hand",0,1,1,1),
            field("Show held items",0,1,1,1),field("Hand sway",0,1,1,1),
            field("Show pumpkin mask",0,1,1,1),field("Show portal effect",0,1,1,1),
            field("Show vignette",0,1,1,1),
            field("Fire height",0,100,100,5),field("Fire opacity",0,100,100,5)),
        HIT_DELAY_FIX("Hit Delay Fix","Controls","Remove the extra delay after a missed attack."),
        MODERN_KEYBINDS("Modern Keybind Handling", "Controls", "Resume held keys when a menu closes."),
        SCROLL("Hotbar scrolling","Controls","Change how the mouse wheel moves between slots.",
            field("Reverse scrolling",0,1,0,1),field("Stop at ends",0,1,1,1)),
        PARTY("Party","World","Play with friends on Gore. Type /gp and a message to talk to your party.",
            field("Get invites",0,1,1,1)),
        PING("Party pings","World","Point out a block to your party. Hold the key and scroll to choose a kind.",
            field("Seconds shown",3,15,8,1),field("Size",50,200,100,10),field("Sound",0,1,1,1)),
        TEAM_TAGGER("Team tagger","World","Markers over teammates. Far ones show too if they are in your party or the server shares its teams.",
            field("Party members",0,1,1,1),field("Server team",0,1,1,1),field("Party through blocks",0,1,0,1),
            field("Distance",0,1,1,1),color("Party color",0xffef3030),color("Team color",0xfff2e9e1),
            color("Marked color",0xfff4b76b),field("Size",50,200,100,10),field("Share position with party",0,1,1,1)),
        CENTERED_INVENTORY("Centered inventory","Interface","Keep the inventory in the middle while a potion effect is on."),
        TNT_TIMER("TNT timer","World","Show how long lit TNT has left.",
            field("Show as",0,1,0,1),field("Decimals",0,2,1,1),color("Start color",0xff55ff55),color("End color",0xffff4040),
            field("Size",50,200,100,10),field("Background",0,1,1,1),field("Adjust fuse",-80,80,0,1),
            field("Distance",8,64,64,4)),
        BARRIERS("Barrier outlines","World","Draw lines around invisible barrier blocks near you.",
            color("Outline color",0xffff4545),field("Outline opacity",0,100,90,5),field("Line width",1,4,2,1),
            field("Distance",4,32,16,1),field("Join blocks",0,1,0,1),color("Fill color",0xffff4545),
            field("Fill opacity",0,100,0,5)),
        HUNGER_SATURATION("Hunger saturation","Interface","Show your hidden saturation as an outline on the hunger bar.",
            field("Preview held food",0,1,1,1),color("Outline color",0xffffc94a),field("Outline opacity",20,100,100,5)),
        BLOCKHIT_SOUND("Blockhit sound","Interface","Plays a sound when you block a hit with your sword.",
            field("Sound",0,4,0,1),field("Volume",10,100,60,5),field("Pitch",50,200,100,5)),
        CLEAR_GLASS("Clear glass","World","See straight through glass. It is still there, just not drawn.",
            field("Glass blocks",0,1,1,1),field("Glass panes",0,1,1,1),field("Stained glass",0,1,0,1)),
        NO_PARTICLES("No particles","Visual","Turns off every particle: hits, explosions, smoke, potions and all others."),
        NO_FOG("No fog","Visual","No fog in the distance. Water, lava and blindness keep theirs."),
        CUSTOM_SKY("Custom sky","World","Show the sky from your resource pack."),
        CLIPS("Clips","World","Save the fight you just had, watch it again and make a video of it. Starts with the next world or server you join.",
            field("Clip length",15,300,60,15),field("Save chat",0,1,0,1),field("Record microphone",0,1,0,1),field("Good moments",0,3,1,1),
            field("Hits for a combo",2,20,5,1),field("Keep going after",0,15,3,1),field("Most space",0,100,0,5),field("Go on over servers",0,1,0,1));

        public final String title, group, help;
        public final Field[] fields;
        public boolean enabled;
        Mod(String title, String group, String help, Field... fields) {
            this.title=title; this.group=group; this.help=help; this.fields=fields;
        }
        public int get(int i) { return fields[i].value; }
        /** Every setting back to how it came. Whether it is on stays, and so do its keys. */
        public void reset() { for(Field f:fields)f.value=f.initial; }
    }
    public static final class Field {
        public final String title;
        public final int low, high, initial, step;
        public int value;
        public final boolean color;
        private Field(String title,int low,int high,int initial,int step,boolean color) {
            this.color=color;
            this.title=title;this.low=low;this.high=high;this.initial=initial;this.step=step;this.value=initial;
        }
        public void change(int direction) { value=Math.max(low,Math.min(high,value+step*direction)); }
    }
    private static Field[] vanillaHudFields(){
        int end=VanillaHudLayout.COUNT*VanillaHudLayout.STRIDE;
        Field[] fields=new Field[end+VanillaHudLayout.MOUNT+1-VanillaHudLayout.HEALTH];
        for(int i=end;i<fields.length;i++)fields[i]=field("Reverse direction",0,1,0,1);
        for(int start=0;start<end;start+=VanillaHudLayout.STRIDE){
            fields[start]=field("Show element",0,1,1,1);
            fields[start+1]=field("Offset X",-320,320,0,1);
            fields[start+2]=field("Offset Y",-240,100,0,1);
            fields[start+3]=field("Scale",50,200,100,5);
        }
        return fields;
    }

    public static final int POSE_STRIDE=5;
    private static Field[] itemPoseFields(){
        Field[] fields=new Field[5*POSE_STRIDE];
        for(int start=0;start<fields.length;start+=POSE_STRIDE){
            fields[start]=field("Offset X",-60,60,0,1);
            fields[start+1]=field("Offset Y",-60,60,0,1);
            fields[start+2]=field("Offset Z",-60,60,0,1);
            fields[start+3]=field("Item scale",30,180,100,5);
            fields[start+4]=field("Roll",-180,180,0,1);
        }
        return fields;
    }

    private static Field[] particleFields(){
        String[] names={"Critical hits","Potion effects","Explosions","Smoke","Ambient","Flames","Portals",
            "Water","Redstone","Fireworks","Hearts and notes","Debris"};
        int n=ParticleStyle.COUNT;
        Field[] fields=new Field[n*5];
        for(int group=0;group<n;group++){
            int base=n+group*4;
            fields[group]=field(names[group],0,100,group==1?75:group>=2&&group<=4?50:100,5);
            fields[base]=field("Size",25,250,100,5);
            fields[base+1]=field("Fade window",0,100,0,5);
            fields[base+2]=field("Custom tint",0,1,0,1);
            fields[base+3]=color("Tint color",0xffffffff);
        }
        return fields;
    }
    private static Field field(String title,int low,int high,int initial,int step) { return new Field(title,low,high,initial,step,false); }
    private static Field color(String title,int initial) { return new Field(title,0,COLORS.length-1,initial,1,true); }

    public static final class Layout {
        public int x,y,scale=100,color=0,background=0,format=0;
        public int divider,hideSeconds;
        public String caption="";
        public final gg.gore.client.hud.HudOptions options=new gg.gore.client.hud.HudOptions();
        /** Everything but its place back to how it came. */
        public void reset(Widget widget){
            Layout fresh=new Layout();
            scale=fresh.scale;color=fresh.color;background=fresh.background;shadow=fresh.shadow;
            format=fresh.format;divider=fresh.divider;hideSeconds=fresh.hideSeconds;caption=fresh.caption;
            options.reset(widget.ordinal());
            revision++;
        }
        /** Copy only presentation. The target retains its placement and displayed data. */
        public void copyStyle(Layout from,boolean typography){
            scale=from.scale;color=from.color;background=from.background;shadow=from.shadow;
            for(gg.gore.client.hud.HudOptions.Control option:gg.gore.client.hud.HudOptions.Control.values()){
                if(option.ordinal()<gg.gore.client.hud.HudOptions.Control.BG_COLOR.ordinal())continue;
                if(!typography&&option.ordinal()>gg.gore.client.hud.HudOptions.Control.RADIUS.ordinal())break;
                options.set(option,from.options.get(option));
            }
            revision++;
        }
        public boolean shadow=true;
        public int revision;
    }
    /** The media card starts at the right edge like the original it is based on, on a half see-through background. */
    private static final int MEDIA=Widget.MEDIA.ordinal();
    private static final Layout[][] layouts = new Layout[gg.gore.client.hud.HudProfiles.Profile.values().length][Widget.values().length];
    public static final boolean[] pixels = new boolean[225];
    static {
        for (Layout[] profile: layouts) for(int i=0;i<profile.length;i++) {
            Layout l=new Layout();l.x=homeX(i);l.y=homeY(i);profile[i]=l;
        }
        for(int i=4;i<11;i++){ pixels[7*15+i]=true;pixels[i*15+7]=true; }
    }
    /** The party list has several lines, so it starts beside the column instead of on top of the chat. */
    /** From here on the first column would run off a small window. */
    private static final int SECOND=Widget.HEALTH.ordinal();
    private static int homeX(int i){return i==MEDIA?8192:i>=SECOND?160:i==Widget.PARTY.ordinal()?160:8;}
    private static int homeY(int i){return i==MEDIA?1:i>=SECOND?68+12*(i-SECOND):i==Widget.PARTY.ordinal()?8:8+12*i;}
    public static Layout layout(Widget widget) {
        return layouts[gg.gore.client.hud.HudProfiles.get().current().ordinal()][widget.ordinal()];
    }

    public static Layout layout(gg.gore.client.hud.HudProfiles.Profile profile,Widget widget) {
        return layouts[profile.ordinal()][widget.ordinal()];
    }

    private static boolean defaultMod(Mod mod){return mod==Mod.HIT_DELAY_FIX||mod==Mod.MODERN_KEYBINDS||mod==Mod.VIGNETTE||mod==Mod.RAW||mod==Mod.CHUNK_FADE||mod==Mod.CENTERED_INVENTORY||mod==Mod.NAMETAGS||mod==Mod.CUSTOM_SKY||mod==Mod.OPTIFINE_CAPES;}

    static Properties normalizeStudioFile(Properties in,boolean legacyChunkFade){
        if(in.containsKey(Mod.CHUNK_FADE.name()))return normalize(in);
        Properties migrated=new Properties();
        migrated.putAll(in);
        put(migrated,Mod.CHUNK_FADE.name(),legacyChunkFade);
        return normalize(migrated);
    }

    private static Properties normalizeStudioFile(Properties in){
        return normalizeStudioFile(in,RenderOptions.legacyChunkFadePreference());
    }

    private static Properties baseline(){
        if(saved==null)saved=normalize(new Properties());
        return saved;
    }
    /** The settings file has no word about it yet: a first start, or an action that is new. */
    static boolean unsavedKey(String key){return disk!=null&&!disk.properties.containsKey(key);}
    public static int readInt(String key,int fallback,int low,int high){
        return number(baseline(),key,fallback,low,high);
    }
    private static int number(Properties in,String key,int fallback,int low,int high){
        String value=in.getProperty(key);
        return value==null?fallback:Math.max(low,Math.min(high,Integer.parseInt(value)));
    }
    private static int readColor(Properties in,String key,int fallback){
        String value=in.getProperty(key);
        if(value==null)return fallback;
        int color=Integer.parseInt(value);
        if(!StudioColors.valid(color))throw new IllegalArgumentException("Invalid color");
        return color;
    }
    private static boolean readBoolean(Properties in,String key,boolean fallback){
        String value=in.getProperty(key);
        if(value==null)return fallback;
        if("true".equalsIgnoreCase(value))return true;
        if("false".equalsIgnoreCase(value))return false;
        throw new IllegalArgumentException("Invalid setting flag");
    }
    private static void put(Properties out,String key,int value){out.setProperty(key,Integer.toString(value));}
    private static void put(Properties out,String key,boolean value){out.setProperty(key,Boolean.toString(value));}

    /** Validate the entire known schema before publishing any field. Retain
     * legacy numeric bounds, migration defaults, and all unknown properties. */
    static Properties normalize(Properties in){
        Properties out=new Properties();
        out.putAll(in);
        put(out,"left",readBoolean(in,"left",false));
        put(out,"reduceMotion",readBoolean(in,"reduceMotion",false));
        put(out,"goreFont",readBoolean(in,"goreFont",false));
        put(out,"menuTheme",number(in,"menuTheme",0,0,2));
        put(out,"sunColor",readColor(in,"sunColor",SUN_COLOR));
        put(out,"hannahColor",readColor(in,"hannahColor",HANNAH_COLOR));
        put(out,"discordPresence",readBoolean(in,"discordPresence",true));
        if(in.containsKey("PACKS"))put(out,"PACKS",readBoolean(in,"PACKS",false));
        for(Mod m:Mod.values()){
            put(out,m.name(),readBoolean(in,m.name(),defaultMod(m)));
            for(int i=0;i<m.fields.length;i++){
                Field f=m.fields[i];String key=m.name()+"."+i;
                put(out,key,f.color?readColor(in,key,f.initial):number(in,key,f.initial,f.low,f.high));
            }
        }
        // Import the old effective preference once. Keep the legacy slot so fire
        // height and opacity remain at indices 9 and 10 in existing profiles.
        if (!in.containsKey("VIGNETTE") && readBoolean(out,"OVERLAYS",false)) {
            put(out,"VIGNETTE",!"0".equals(out.getProperty("OVERLAYS.8")));
        }
        for(int p=0;p<layouts.length;p++)for(int i=0;i<layouts[p].length;i++){
            String k="hud."+p+"."+i+".";
            put(out,k+"x",number(in,k+"x",homeX(i),0,8192));
            put(out,k+"y",number(in,k+"y",homeY(i),0,8192));
            put(out,k+"scale",number(in,k+"scale",100,50,250));
            put(out,k+"color",readColor(in,k+"color",0));
            put(out,k+"bg",number(in,k+"bg",i==MEDIA?50:0,0,100));
            int maxFormat=i==Widget.CPS.ordinal()?5:i==Widget.CLOCK.ordinal()||i==Widget.SATURATION.ordinal()?3:
                i==Widget.GAME_CLOCK.ordinal()||i==Widget.SESSION.ordinal()?1:2;
            put(out,k+"format",number(in,k+"format",0,0,maxFormat));
            if(i==Widget.CPS.ordinal()){
                put(out,k+"divider",number(in,k+"divider",0,0,3));
                put(out,k+"hideSeconds",number(in,k+"hideSeconds",0,0,30));
            }
            if(i==Widget.CPS.ordinal()||Widget.values()[i].ownText()){
                String caption=in.getProperty(k+"caption","");
                if(caption.length()>(i==Widget.CPS.ordinal()?12:64)||caption.indexOf('§')>=0
                    ||caption.codePoints().anyMatch(ch->Character.isISOControl(ch)||ch>=0xd800&&ch<=0xdfff))
                    throw new IllegalArgumentException("Invalid widget text");
                out.setProperty(k+"caption",caption);
            }
            gg.gore.client.hud.HudOptions.validate(out,k,i);
            put(out,k+"shadow",readBoolean(in,k+"shadow",i!=MEDIA));
        }
        for(StudioInput.Action a:StudioInput.Action.values()){
            String key="keys."+a.name();
            put(out,key,number(in,key,a.defaultKey,-100,255));
        }
        String grid=in.getProperty("crosshair.pixel");
        if(grid!=null){
            if(grid.length()!=pixels.length)throw new IllegalArgumentException("Invalid pixel grid length");
            for(int i=0;i<grid.length();i++)if(grid.charAt(i)!='0'&&grid.charAt(i)!='1')
                throw new IllegalArgumentException("Invalid pixel grid data");
        }else{
            StringBuilder defaultGrid=new StringBuilder(pixels.length);
            for(int y=0;y<15;y++)for(int x=0;x<15;x++)
                defaultGrid.append(x==7&&y>=4&&y<11||y==7&&x>=4&&x<11?'1':'0');
            grid=defaultGrid.toString();
        }
        out.setProperty("crosshair.pixel",grid);
        return out;
    }

    private static void apply(Properties snapshot){
        saved=snapshot;
        left=readBoolean(snapshot,"left",false);
        reducedMotion=readBoolean(snapshot,"reduceMotion",false);
        goreFont=readBoolean(snapshot,"goreFont",false);
        menuTheme=number(snapshot,"menuTheme",0,0,2);
        sunColor=readColor(snapshot,"sunColor",SUN_COLOR);
        hannahColor=readColor(snapshot,"hannahColor",HANNAH_COLOR);
        setDiscordPresence(readBoolean(snapshot,"discordPresence",true));
        for(Mod m:Mod.values()){
            m.enabled=readBoolean(snapshot,m.name(),defaultMod(m));
            for(int i=0;i<m.fields.length;i++)m.fields[i].value=Integer.parseInt(snapshot.getProperty(m.name()+"."+i));
        }
        for(int p=0;p<layouts.length;p++)applyLayout(snapshot,p);
        String grid=snapshot.getProperty("crosshair.pixel");
        for(int i=0;i<pixels.length;i++)pixels[i]=grid.charAt(i)=='1';
        StudioInput.load();
        StudioInput.applyRaw();
    }

    private static void applyLayout(Properties snapshot,int p){
        for(int i=0;i<layouts[p].length;i++){
            Layout l=layouts[p][i];String k="hud."+p+"."+i+".";
            int x=Integer.parseInt(snapshot.getProperty(k+"x")),y=Integer.parseInt(snapshot.getProperty(k+"y"));
            int scale=Integer.parseInt(snapshot.getProperty(k+"scale")),color=Integer.parseInt(snapshot.getProperty(k+"color"));
            int bg=Integer.parseInt(snapshot.getProperty(k+"bg")),format=Integer.parseInt(snapshot.getProperty(k+"format"));
            String caption=snapshot.getProperty(k+"caption","");
            if(!caption.equals(l.caption)){l.caption=caption;l.revision++;}
            if(l.options.read(snapshot,k,i))l.revision++;
            boolean shadow=readBoolean(snapshot,k+"shadow",i!=MEDIA);
            if(i==Widget.CPS.ordinal()){
                int divider=number(snapshot,k+"divider",0,0,3),hide=number(snapshot,k+"hideSeconds",0,0,30);
                if(l.divider!=divider||l.hideSeconds!=hide)l.revision++;
                l.divider=divider;l.hideSeconds=hide;
            }
            if(l.x!=x||l.y!=y||l.scale!=scale||l.color!=color||l.background!=bg||l.format!=format||l.shadow!=shadow)l.revision++;
            l.x=x;l.y=y;l.scale=scale;l.color=color;l.background=bg;l.format=format;l.shadow=shadow;
        }
    }

    /** Only stage into an unused profile slot. A failed HUD write cannot affect existing layouts. */
    public static boolean prepareLayout(gg.gore.client.hud.HudProfiles.Profile slot,HudPreset preset){
        if(gg.gore.client.hud.HudProfiles.get().exists(slot))return false;
        int index=slot.ordinal();
        Properties previous=draft();
        applyLayout(preset.snapshot(slot),index);
        if(save())return true;
        applyLayout(previous,index);
        return false;
    }

    public static void setDiscordPresence(boolean on){
        discordPresence=on;
        DiscordPresence.enabled(on);
    }

    public static void load(){
        Properties next;
        try{
            StudioSettingsFile.Version candidate=StudioSettingsFile.read(FILE);
            next=normalizeStudioFile(candidate.properties);
            disk=candidate;
            readWarning="";
        }catch(IOException|IllegalArgumentException|SecurityException ex){
            // Last good settings (or normal first-launch defaults), no partial
            // Properties.load result and no authorization to rewrite the file.
            disk=null;next=saved==null?normalizeStudioFile(new Properties()):baseline();
            readWarning="Studio settings unreadable. Original file protected.";
        }
        saveWarning="";
        apply(next);
    }

    public static boolean separatePacksEarly(){
        String launcher=System.getProperty("gore.separatePacks");
        if(launcher!=null)return Boolean.parseBoolean(launcher);
        try{
            Properties next=normalize(StudioSettingsFile.read(FILE).properties);
            return readBoolean(next,"PACKS",false);
        }catch(IOException|IllegalArgumentException|SecurityException ex){return false;}
    }

    static Properties draft(){
        Properties next=new Properties();
        next.putAll(baseline());
        StudioInput.save(next);
        put(next,"left",left);
        put(next,"reduceMotion",reducedMotion);
        put(next,"goreFont",goreFont);
        put(next,"menuTheme",menuTheme);
        put(next,"sunColor",sunColor);
        put(next,"hannahColor",hannahColor);
        put(next,"discordPresence",discordPresence);
        for(Mod m:Mod.values()){
            put(next,m.name(),m.enabled);
            for(int i=0;i<m.fields.length;i++)put(next,m.name()+"."+i,m.get(i));
        }
        for(int p=0;p<layouts.length;p++)for(int i=0;i<layouts[p].length;i++){
            Layout l=layouts[p][i];String k="hud."+p+"."+i+".";
            if(i==Widget.CPS.ordinal()||Widget.values()[i].ownText())next.setProperty(k+"caption",l.caption);
            l.options.write(next,k,i);
            put(next,k+"x",l.x);put(next,k+"y",l.y);
            put(next,k+"scale",l.scale);put(next,k+"color",l.color);
            put(next,k+"bg",l.background);put(next,k+"shadow",l.shadow);put(next,k+"format",l.format);
            if(i==Widget.CPS.ordinal()){put(next,k+"divider",l.divider);put(next,k+"hideSeconds",l.hideSeconds);}
        }
        StringBuilder grid=new StringBuilder(pixels.length);
        for(boolean pixel:pixels)grid.append(pixel?'1':'0');
        next.setProperty("crosshair.pixel",grid.toString());
        return normalize(next);
    }

    public static String notice(){
        return !saveWarning.isEmpty()?saveWarning:!readWarning.isEmpty()?readWarning:error;
    }
    public static String saveProblem(){return saveWarning;}

    public static boolean save(){return save(false);}
    public static boolean retrySave(){return save(true);}
    private static boolean save(boolean retry){
        try{
            Properties next=draft();
            if(next.equals(baseline())){
                // An idle open/close must neither migrate nor manufacture a file.
                saveWarning="";return true;
            }
            StudioSettingsFile.Version expected=disk;
            if(retry){
                StudioSettingsFile.Version current=StudioSettingsFile.read(FILE);
                // Explicit retry may accept a mere reformat, restored access to
                // the same settings, or a protected original moved aside.
                if(current.sameBytes(expected)||current.exists()&&normalizeStudioFile(current.properties).equals(baseline())
                        ||expected==null&&!current.exists())expected=current;
                else{
                    saveWarning="Studio file differs on disk. Restart to load it.";
                    return false;
                }
            }
            if(expected==null){
                saveWarning="Studio file protected. Move it aside before retrying.";
                return false;
            }
            StudioSettingsFile.Version committed=StudioSettingsFile.replace(FILE,expected,next);
            disk=committed;saved=next;
            readWarning="";saveWarning="";
            return true;
        }catch(StudioSettingsFile.Changed|FileAlreadyExistsException ex){
            saveWarning="Studio file changed on disk. No changes written.";
        }catch(IOException|IllegalArgumentException|SecurityException ex){
            saveWarning=disk==null?"Studio file still protected. No changes written.":"Could not save Studio settings. No changes written.";
        }
        return false;
    }

    public static void discardUnsaved(){
        // Revert only Studio properties. A waypoint, profile, cape or other
        // preference already saved by a different subsystem remains saved.
        apply(baseline());
        saveWarning="";
    }

    private StudioConfig(){}
}
