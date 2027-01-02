package dev.goreclient.port1710.studio;

import dev.goreclient.port1710.hud.HudOptions;
import dev.goreclient.port1710.hud.HudProfiles;
import dev.goreclient.port1710.hud.HudProfiles.Widget;
import java.io.IOException;
import dev.goreclient.port1710.guard.ProtectedProperties;
import java.util.Properties;

public final class StudioConfig {
    public static final int WHITE = 0xfff3f0e7, MINT = 0xffa9edcb, GOLD = 0xfff4b76b, BLUE = 0xffa6caff, RED = 0xfffc878c;
    public static final int[] COLORS = {WHITE, MINT, GOLD, BLUE, RED, 0xff202329};
    private static final ProtectedProperties store=new ProtectedProperties(
        ()->dev.goreclient.port1710.guard.PortFolders.config("studio.properties"),1024*1024,"studio.properties");
    private static final Properties values = new Properties();
    private static Properties baseline;
    private static String saveWarning="";
    public static boolean left;
    public static boolean reducedMotion, minimalBob;
    /** The scratched letters of the first main menu in all of Gore's menus. */
    public static boolean goreFont;
    /** The look of Gore's menus: 0 Gore, 1 Sun mode, 2 Hannah mode. The last two have no blood, and each keeps its own color. */
    public static int menuTheme;
    public static final int SUN_COLOR=0xffd8b56c,HANNAH_COLOR=0xffd38aa0;
    public static int sunColor=SUN_COLOR,hannahColor=HANNAH_COLOR;
    public static int menuColor(int theme){return theme==1?sunColor:hannahColor;}
    public static boolean discordPresence=true;
    public static void setDiscordPresence(boolean on) {
        discordPresence=on;
        DiscordPresence.enabled(on);
    }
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
        ANIMATIONS("Animations", "Visual", "This game already has the 1.7 poses. Tune how much the hand and camera move.",
            // The first six and 10 to 13 restore 1.7 poses on 1.8.9. This game draws them itself, so they stay reserved.
            field("Block-hitting", 0, 1, 1, 1), field("Swing while using", 0, 1, 1, 1), field("Old bow draw", 0, 1, 1, 1),
            field("Old sneak camera", 0, 1, 1, 1), field("Old food / drink pose", 0, 1, 1, 1), field("Old fishing rod", 0, 1, 1, 1),
            field("Equip motion",0,150,100,5),field("Swing rotation",0,150,100,5),
            field("Sneak easing",0,95,40,5), field("Always Swing", 0, 1, 1, 1),
            field("Old item positions", 0, 1, 1, 1), field("Old third-person poses", 0, 1, 1, 1),
            field("Red armor when hurt", 0, 1, 1, 1), field("Old item switching", 0, 1, 1, 1),
            field("Swing at air while using", 0, 1, 0, 1)),
        NAMETAGS("Nametags", "Interface", "Style visible names and the Gore logo beside them.",
            color("Text color",0xffffffff),field("Show own name",0,1,1,1),field("Show own badge",0,1,1,1),
            field("Gore logo size",8,16,12,1),field("Tag scale",60,180,100,5),field("Tag height",-10,24,0,1),
            color("Background color",0xff000000),field("Background opacity",0,100,25,5),
            field("Side padding",0,12,1,1),field("Vertical padding",0,8,1,1),field("Corner radius",0,10,0,1),
            field("Show Gore badges",0,1,1,1),field("Text shadow",0,1,0,1)),
        VANILLA_HUD("Vanilla HUD","Interface","Move all status icons together or adjust individual rows.",vanillaHudFields()),
        WEATHER("Weather", "Visual", "Set local rain, snow and storm intensity. Zero clears the sky.",
            field("Precipitation", 0, 100, 0, 5), field("Thunder", 0, 100, 0, 5)),
        ENCHANT_LEVELS("Numeric enchantments","Interface","Show enchantment levels as numbers.",
            field("Hide level one",0,1,0,1),field("Use parentheses",0,1,0,1)),
        NIGHT_VISION("Night vision","Visual","Control the potion effect and its final pulse.",
            field("Effect strength",0,100,100,5),field("Steady brightness",0,1,1,1)),
        OVERLAYS("First-person overlays","Visual","Adjust fire height, opacity and first-person effects.",
            field("Show fire",0,1,1,1),field("Show underwater tint",0,1,1,1),
            field("Show in-block tint",0,1,1,1),field("Show empty hand",0,1,1,1),
            field("Show held items",0,1,1,1),field("Hand sway",0,1,1,1),
            field("Show pumpkin mask",0,1,1,1),field("Show portal effect",0,1,1,1),
            field("Show vignette",0,1,1,1),
            field("Fire height",0,100,100,5),field("Fire opacity",0,100,100,5)),
        SCROLL("Hotbar scrolling","Controls","Change how the mouse wheel moves between slots.",
            field("Reverse scrolling",0,1,0,1),field("Stop at ends",0,1,1,1)),
        OPTIFINE_CAPES("OptiFine capes","Visual","See the OptiFine capes of other players, and your own. They come from OptiFine's server by player name."),
        CAPE_MOTION("Cape motion","Visual","Change how capes move on your screen.",
            field("Base tilt",0,45,6,1),field("Movement",0,175,100,5),
            field("Side sway",0,175,100,5),field("Wind",0,100,0,5),
            field("Wind speed",10,250,100,5),field("Own cape only",0,1,1,1),
            field("Show other capes",0,1,1,1)),
        ITEM_POSE("Item positions","Visual","Adjust each first-person item group separately. Maps keep their own pose.",itemPoseFields()),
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
        WORLD_COLOR("Color grading", "Visual", "Pick a look or set the colors of the world yourself. The HUD stays as it is.",
            field("Saturation", -100, 500, 120, 5),field("Hue rotation",-180,180,0,1),
            field("Contrast",0,200,100,5),field("Exposure",-50,50,0,1),
            field("Brightness",0,200,100,5),field("Gamma",50,200,100,5),
            field("Temperature",-100,100,0,5),field("Tint",-100,100,0,5),field("Vibrance",-100,100,0,5),
            field("Highlights",-100,100,0,5),field("Shadows",-100,100,0,5),field("Fade",0,100,0,5)),
        PARTICLE_STYLE("Particles", "Visual", "Choose a group to adjust its amount, size, fade and color.",particleFields()),
        ENHANCED_AO("Enhanced AO","Visual","Blend inset faces with neighboring light on Maximum smooth lighting."),
        MODERN_KEYBINDS("Modern Keybind Handling","Controls","Resume held keys when a menu closes."),
        VIGNETTE("Vignette","Visual","Darken the screen edges on Fast or Fancy graphics.",
            field("Minimum strength",0,100,25,5)),
        HIT_DELAY_FIX("Hit Delay Fix","Controls","Remove the extra delay after a missed attack."),
        CHUNK_FADE("Chunk Fade", "Visual", "Fade distant terrain in from fog."),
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
            fields[start+2]=field("Offset Y",-320,320,0,1);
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
        public boolean shadow=true;
        public final HudOptions options=new HudOptions();
        // Only a genuinely missing anchor may flow. Explicit old defaults are user data too.
        public boolean automatic=true;
        public void anchor(int px,int py){
            if(automatic || x!=px || y!=py){automatic=false;x=px;y=py;revision++;}
        }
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
            for(HudOptions.Control option:HudOptions.Control.values()){
                if(option.ordinal()<HudOptions.Control.BG_COLOR.ordinal())continue;
                if(!typography&&option.ordinal()>HudOptions.Control.RADIUS.ordinal())break;
                options.set(option,from.options.get(option));
            }
            revision++;
        }
        public int revision;
        public String caption="";
    }
    /** The media card starts at the right edge like the original it is based on, on a half see-through background. */
    private static final int MEDIA=Widget.MEDIA.ordinal();
    private static final Layout[][] layouts = new Layout[HudProfiles.Profile.values().length][Widget.values().length];
    public static final boolean[] pixels = new boolean[225];
    static {
        for (Layout[] profile: layouts) for(int i=0;i<profile.length;i++) {
            Layout l=new Layout();l.x=8;l.y=8+12*i;profile[i]=l;
        }
        for(int i=4;i<11;i++){ pixels[7*15+i]=true;pixels[i*15+7]=true; }
    }
    public static Layout layout(Widget widget) {
        return layouts[HudProfiles.get().current().ordinal()][widget.ordinal()];
    }

    public static Layout layout(dev.goreclient.port1710.hud.HudProfiles.Profile profile,Widget widget) {
        return layouts[profile.ordinal()][widget.ordinal()];
    }

    private static int number(Properties in,String key,int fallback,int low,int high) {
        try {return Math.max(low,Math.min(high,Integer.parseInt(in.getProperty(key))));}
        catch (NumberFormatException e) {return fallback;}
    }
    private static int readColor(Properties in,String key,int fallback) {
        try {
            int code=Integer.parseInt(in.getProperty(key));
            return StudioColors.valid(code)?code:fallback;
        } catch(NumberFormatException ex){return fallback;}
    }
    /** Read before the settings are applied, for the key table. */
    /** The settings file has no word about it yet: a first start, or an action that is new. */
    static boolean unsavedKey(String key){return !values.containsKey(key);}
    public static int readInt(String key,int fallback,int low,int high){return number(values,key,fallback,low,high);}
    // The rows of the vanilla HUD have their own names since the 12-row layout. The four older groups are left as they were.
    private static String id(Mod m){return m==Mod.VANILLA_HUD?"VANILLA_ROWS":m.name();}
    public static boolean validCaption(String value){
        return value!=null&&value.length()<=64&&value.indexOf('\u00a7')<0&&value.codePoints()
            .noneMatch(c->Character.isISOControl(c)||c>=0xd800&&c<=0xdfff);
    }
    private static void validate(Properties input) throws IOException {
        if(!"1".equals(input.getProperty("format","1")))throw new IOException("unsupported Studio settings version");
        for(String key:input.stringPropertyNames()){
            String value=input.getProperty(key);
            boolean toggle=key.equals("discordPresence")||key.equals("left")||key.equals("reduceMotion")||key.equals("goreFont")||key.equals("minimalBob");
            boolean number=false;
            if(key.endsWith(".caption") && key.startsWith("hud.") && !validCaption(value))
                throw new IOException("invalid HUD caption");
            if(key.equals("crosshair.pixel")&&!value.matches("[01]{225}"))throw new IOException("invalid crosshair mask");
            for(Mod m:Mod.values()){
                String id=m.name();
                if(key.equals(id))toggle=true;
                else if(key.startsWith(id+".")){
                    for(int i=0;i<m.fields.length;i++)if(key.equals(id+"."+i))number=true;
                }
                if(m==Mod.VANILLA_HUD&&key.startsWith("VANILLA_ROWS."))number=true;
            }
            for(StudioInput.Action action:StudioInput.Action.values())if(key.equals("keys."+action.name()))number=true;
            if(key.matches("hud\\.\\d+\\.\\d+\\.(x|y|scale|color|bg|format|divider|hideSeconds)"))number=true;
            if(key.matches("hud\\.\\d+\\.\\d+\\.shadow"))toggle=true;
            if(toggle&&!value.equalsIgnoreCase("true")&&!value.equalsIgnoreCase("false"))
                throw new IOException("invalid Studio switch");
            if(number)Integer.parseInt(value);
        }
    }
    public static boolean settingsReadOnly(){return store.readOnly();}
    public static String displayedError(){
        if(store.readOnly())return store.notice();
        if(!error.isEmpty())return error;
        return HudProfiles.get().protectionNotice();
    }
    /** What the menu shows: a failed save first, then a protected file. */
    public static String notice(){
        return !saveWarning.isEmpty()?saveWarning:displayedError();
    }
    public static String saveProblem(){return !saveWarning.isEmpty()?saveWarning:displayedError();}
    public static void load() {
        try {
            Properties snapshot=store.load(StudioConfig::validate);
            values.clear();values.putAll(snapshot);
        } catch(IOException ex){error=store.notice();}
        apply(values);
        if(store.readOnly())setDiscordPresence(false);
        baseline=draft();
    }
    private static void apply(Properties in){
        if(in!=values){values.clear();values.putAll(in);}
        left=Boolean.parseBoolean(values.getProperty("left"));
        setDiscordPresence(Boolean.parseBoolean(values.getProperty("discordPresence","true")));
        minimalBob=Boolean.parseBoolean(values.getProperty("minimalBob"));
        reducedMotion=Boolean.parseBoolean(values.getProperty("reduceMotion"));
        goreFont=Boolean.parseBoolean(values.getProperty("goreFont"));
        menuTheme=number(values,"menuTheme",0,0,2);
        sunColor=readColor(values,"sunColor",SUN_COLOR);
        hannahColor=readColor(values,"hannahColor",HANNAH_COLOR);
        for(Mod m:Mod.values()) {
            m.enabled=available(m)&&defaultEnabled(m,values.getProperty(m.name()));
            for(int i=0;i<m.fields.length;i++){
                Field f=m.fields[i];String key=id(m)+"."+i;
                f.value=f.color?readColor(values,key,f.initial):number(values,key,f.initial,f.low,f.high);
            }
        }
        if(!values.containsKey("VANILLA_ROWS.0"))moveOldGroups(values);
        // Migrate the old effective opt-out, not a dormant Overlays field. An
        // explicit standalone preference wins. Retain slot 8 and fire slots 9/10.
        if(!values.containsKey(Mod.VIGNETTE.name()) && Mod.OVERLAYS.enabled)
            Mod.VIGNETTE.enabled=Mod.OVERLAYS.get(8)!=0;
        for(int p=0;p<layouts.length;p++)applyLayout(values,p);
        String grid=values.getProperty("crosshair.pixel","");
        if(grid.length()==pixels.length)for(int i=0;i<pixels.length;i++)pixels[i]=grid.charAt(i)=='1';
        StudioInput.load();
        StudioInput.applyRaw();
    }
    /** Hotbar, status, boss and action used to be the only groups: X, Y and scale each. */
    private static void moveOldGroups(Properties in){
        int[] to={VanillaHudLayout.HOTBAR,VanillaHudLayout.STATUS,VanillaHudLayout.BOSS,VanillaHudLayout.ACTION};
        for(int group=0;group<to.length;group++){
            int first=to[group]*VanillaHudLayout.STRIDE;
            String key="VANILLA_HUD.";
            int size=number(in,key+(group*3+2),100,50,150),y=number(in,key+(group*3+1),0,-320,320);
            // The status bars scaled about a point seven pixels lower.
            if(to[group]==VanillaHudLayout.STATUS)y=Math.max(-320,Math.min(320,y+Math.round(7*(1-size/100f))));
            Mod.VANILLA_HUD.fields[first+1].value=number(in,key+group*3,0,-320,320);
            Mod.VANILLA_HUD.fields[first+2].value=y;
            Mod.VANILLA_HUD.fields[first+3].value=size;
        }
    }
    private static int formats(int widget){
        return widget==Widget.CPS.ordinal()?5:widget==Widget.CLOCK.ordinal()||widget==Widget.SATURATION.ordinal()?3:
            widget==Widget.GAME_CLOCK.ordinal()||widget==Widget.SESSION.ordinal()?1:2;
    }
    private static void applyLayout(Properties in,int p){
        for(int i=0;i<layouts[p].length;i++){
            Layout l=layouts[p][i];String k="hud."+p+"."+i+".";
            l.automatic=i!=MEDIA&&!in.containsKey(k+"x")&&!in.containsKey(k+"y");
            l.x=number(in,k+"x",i==MEDIA?8192:8,0,8192);l.y=number(in,k+"y",i==MEDIA?1:8+12*i,0,8192);
            l.scale=number(in,k+"scale",100,50,250);l.color=readColor(in,k+"color",0);
            l.background=number(in,k+"bg",i==MEDIA?50:0,0,100);
            l.format=number(in,k+"format",0,0,formats(i));
            l.divider=number(in,k+"divider",0,0,3);l.hideSeconds=number(in,k+"hideSeconds",0,0,30);
            l.shadow=Boolean.parseBoolean(in.getProperty(k+"shadow",i==MEDIA?"false":"true"));
            l.caption="";
            if(Widget.values()[i].ownText()||i==Widget.CPS.ordinal()){
                String text=in.getProperty(k+"caption","");
                if(validCaption(text)&&(i!=Widget.CPS.ordinal()||text.length()<=12))l.caption=text;
            }
            try{l.options.read(in,k,i);}
            catch(IllegalArgumentException damaged){/* A bad style value keeps its default. */}
            l.revision++;
        }
    }

    /** HUD entries only, in range. A shared layout with a bad value is refused as a whole. */
    static Properties normalizeHud(Properties in){
        for(int p=0;p<layouts.length;p++)for(int i=0;i<layouts[p].length;i++){
            String k="hud."+p+"."+i+".";
            HudOptions.validate(in,k,i);
            check(in,k+"x",0,8192);check(in,k+"y",0,8192);check(in,k+"scale",50,250);check(in,k+"bg",0,100);
            check(in,k+"format",0,formats(i));check(in,k+"divider",0,3);check(in,k+"hideSeconds",0,30);
            String color=in.getProperty(k+"color"),shadow=in.getProperty(k+"shadow"),caption=in.getProperty(k+"caption");
            if(color!=null&&!StudioColors.valid(Integer.parseInt(color)))throw new IllegalArgumentException("Invalid color");
            if(shadow!=null&&!"true".equals(shadow)&&!"false".equals(shadow))throw new IllegalArgumentException("Invalid setting flag");
            if(caption!=null&&(!validCaption(caption)||i==Widget.CPS.ordinal()&&caption.length()>12))
                throw new IllegalArgumentException("Invalid widget text");
        }
        return in;
    }
    private static void check(Properties in,String key,int low,int high){
        String value=in.getProperty(key);
        if(value==null)return;
        int n=Integer.parseInt(value);
        if(n<low||n>high)throw new IllegalArgumentException(key);
    }

    /** Only stage into an unused profile slot. A failed HUD write cannot affect existing layouts. */
    public static boolean prepareLayout(HudProfiles.Profile slot,HudPreset preset){
        if(HudProfiles.get().exists(slot))return false;
        int index=slot.ordinal();
        Properties previous=draft();
        applyLayout(preset.snapshot(slot),index);
        if(save())return true;
        applyLayout(previous,index);
        return false;
    }

    /** Only advertise controls with a real 1.7.10 path. Keep other IDs reserved. */
    public static boolean defaultEnabled(Mod m,String saved) {
        return saved==null ? m==Mod.ENHANCED_AO||m==Mod.MODERN_KEYBINDS||m==Mod.VIGNETTE||m==Mod.HIT_DELAY_FIX||m==Mod.CHUNK_FADE||m==Mod.CENTERED_INVENTORY||m==Mod.NAMETAGS||m==Mod.CUSTOM_SKY||m==Mod.OPTIFINE_CAPES : Boolean.parseBoolean(saved);
    }
    /** Animations this game already draws. They keep 1.8.9's order in the file. */
    public static boolean reserved(Field field){
        for(int i=0;i<Mod.ANIMATIONS.fields.length;i++)
            if(Mod.ANIMATIONS.fields[i]==field)return i<6||i>=10&&i<=13;
        return false;
    }
    public static boolean available(Mod m) {
        switch (m) {
            case RAW: case HURT: case FOV: case ZOOM: case FREELOOK: case SPRINT: case BRIGHT: case TIME: case HITBOX:
            case CHAT: case BOARD: case TAB: case NAMETAGS:
            case WEATHER:
            case ENCHANT_LEVELS:
            case NIGHT_VISION:
            case OVERLAYS:
            case SCROLL:
            case CAPE_MOTION:
            case ITEM_POSE:
            case BLOCK_HIGHLIGHT:
            case DAMAGE_TINT:
            case GLINT_COLOR:
            case WORLD_COLOR:
            case PARTICLE_STYLE:
            case ENHANCED_AO:
            case HIT_DELAY_FIX: case CHUNK_FADE: case ANIMATIONS:
            case MODERN_KEYBINDS: case VIGNETTE:
            case PARTY: case PING: case TEAM_TAGGER: case CENTERED_INVENTORY: case TNT_TIMER: case HUNGER_SATURATION: case CLEAR_GLASS: case BLOCKHIT_SOUND: case CLIPS: case CUSTOM_SKY: case NO_PARTICLES: case NO_FOG: case OPTIFINE_CAPES:
            case CROSSHAIR: case BLUR: case WAYPOINTS: case VANILLA_HUD: return true;
            default: return false;
        }
    }
    /** The settings as they would be written now. Unknown entries stay. */
    static Properties draft(){
        Properties next=new Properties();
        next.putAll(values);
        next.setProperty("discordPresence",Boolean.toString(discordPresence));
        next.setProperty("minimalBob",Boolean.toString(minimalBob));
        StudioInput.save(next);
        next.setProperty("left",Boolean.toString(left));
        next.setProperty("reduceMotion",Boolean.toString(reducedMotion));
        next.setProperty("goreFont",Boolean.toString(goreFont));
        next.setProperty("menuTheme",Integer.toString(menuTheme));
        next.setProperty("sunColor",Integer.toString(sunColor));
        next.setProperty("hannahColor",Integer.toString(hannahColor));
        for(Mod m:Mod.values()){
            next.setProperty(m.name(),Boolean.toString(m.enabled));
            for(int i=0;i<m.fields.length;i++)next.setProperty(id(m)+"."+i,Integer.toString(m.get(i)));
        }
        for(int p=0;p<layouts.length;p++)for(int i=0;i<layouts[p].length;i++){
            Layout l=layouts[p][i];String k="hud."+p+"."+i+".";
            if(l.automatic){next.remove(k+"x");next.remove(k+"y");}
            else{
                next.setProperty(k+"x",Integer.toString(l.x));next.setProperty(k+"y",Integer.toString(l.y));
            }
            next.setProperty(k+"scale",Integer.toString(l.scale));next.setProperty(k+"color",Integer.toString(l.color));
            next.setProperty(k+"bg",Integer.toString(l.background));next.setProperty(k+"shadow",Boolean.toString(l.shadow));
            next.setProperty(k+"format",Integer.toString(l.format));
            if(i==Widget.CPS.ordinal()){
                next.setProperty(k+"divider",Integer.toString(l.divider));next.setProperty(k+"hideSeconds",Integer.toString(l.hideSeconds));
            }
            if(Widget.values()[i].ownText()||i==Widget.CPS.ordinal())next.setProperty(k+"caption",l.caption);
            l.options.write(next,k,i);
        }
        StringBuilder grid=new StringBuilder(pixels.length);
        for(boolean pixel:pixels)grid.append(pixel?'1':'0');
        next.setProperty("crosshair.pixel",grid.toString());
        return next;
    }
    /** True when nothing is left unsaved. */
    public static boolean save() {
        Properties next=draft();
        if(next.equals(baseline)){saveWarning="";return true;} // opening and closing the menu writes nothing
        if(store.readOnly()){saveWarning=error=store.notice();return false;}
        try {
            store.save(next,"Gore Client");
            values.clear();values.putAll(next);
            baseline=next;error="";saveWarning="";
            return true;
        } catch(IOException ex){
            saveWarning=error=store.readOnly()?store.notice():"Could not save Gore Client settings";
            return false;
        }
    }
    public static boolean retrySave(){return save();}
    /** Revert only Studio settings. Waypoints, profiles and capes are saved on their own. */
    public static void discardUnsaved(){
        if(baseline!=null)apply(baseline);
        saveWarning="";error="";
    }

    private StudioConfig(){}
}
