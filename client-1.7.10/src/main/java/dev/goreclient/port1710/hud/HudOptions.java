package dev.goreclient.port1710.hud;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import dev.goreclient.port1710.studio.StudioColors;
import dev.goreclient.port1710.hud.HudProfiles.Widget;

/** Settings are keyed by name within each existing profile and widget. */
public final class HudOptions {
    public enum Control {
        KEYS("Movement keys",true), ARROWS("Arrow labels",false), BUTTONS("Mouse buttons",true),
        KEY_CPS("Mouse clicks","Off","With label","Count only"), SPACE("Jump key",true),
        SPACE_LINE("Spacebar line",false), JUMP_PULSE("Jump pulse",false),
        GAP("Key gap",2,0,8," px"), KEY_W("Key width",22,14,48," px"), KEY_H("Key height",12,10,30," px"),
        SPACE_H("Jump height",12,10,30," px"), KEY_RADIUS("Key corners",0,0,8," px"),
        FADE("Key fade",0,0,400," ms"), KEY_BG("Idle color",0xff281f22), PRESS_BG("Pressed color",0xff871122),
        PRESS_TEXT("Pressed text",0xffffffff), KEY_ALPHA("Key opacity",67,0,100,"%"),
        HELMET("Helmet",true), CHEST("Chestplate",true), LEGS("Leggings",true), BOOTS("Boots",true),
        MAIN_HAND("Held item",false), ARROWS_LEFT("Arrow count",false), REVERSE("Reverse order",false),
        ROW("Horizontal",false), SLOT_NAME("Piece names",true), DURABILITY("Durability colors",false),
        FULL_COLOR("Full durability",0xff88ef98), LOW_COLOR("Low durability",0xffff4953),
        ARMOR_ICONS("Item icons",false), ARMOR_BARS("Durability bars",false),
        ICON_ONLY("Hide text with icons",false), BAR_HEIGHT("Bar height",2,1,5," px"),
        BAR_WIDTH("Min bar width",24,12,90," px"), PIECE_GAP("Piece gap",3,0,16," px"),
        X_AXIS("X",true), Y_AXIS("Y",true), Z_AXIS("Z",true), YAW("Yaw",false), PITCH("Pitch",false),
        LABELS("Axis labels",true), STACK("Vertical layout",false), FACING("Add facing",false),
        AXIS_COLORS("Color each axis",false), X_INK("X color",0xffff8888), Y_INK("Y color",0xff92f4ac),
        Z_INK("Z color",0xff91baff), YAW_INK("Yaw color",0xffffdb98), PITCH_INK("Pitch color",0xffbf99ff),
        BEARING("Show bearing",false), SHORT("Abbreviate",false), DIAGONAL("Intercardinals",true),
        SHOW_AXIS("Show axis",false), TICKS("Tick marks",true), HEADING("Heading",false), EDGE("Fade edges",false),
        SPAN("Visible angle",110,75,180,"°"), MARKER("Marker color",0xffde293d), TICK_INK("Tick color",0xffbeb9bc),
        VX("Include X",true), VY("Include Y",false), VZ("Include Z",true), UNITS("Units","b/s","km/h","mph"),
        SMOOTH("Smoothing",0,0,95,"%"), SUFFIX("Show units",true), PREFIX("Show label",true),
        MEMORY("Display","Used","Free","Percent"), TOTAL("Show max",false),
        RATE("Refresh",200,50,2000," ms"), SINGLE("In singleplayer",true), VARIANTS("Match variant",true),
        HIDE_EMPTY("Hide when empty",false), ITEM_NAME("Show name",true), ONLY_HOTBAR("Hotbar only",false),
        GRAPH("History graph",false), GRAPH_WIDTH("Graph width",90,40,180," px"),
        GRAPH_HEIGHT("Graph height",22,10,70," px"),GRAPH_SAMPLES("Samples",60,10,180,""),
        GRAPH_COLOR("Graph color",0xffe13750), GRAPH_LABELS("Show current and peak",false),
        PIN_1("Pin 1",0,0,Integer.MAX_VALUE,""), PIN_2("Pin 2",0,0,Integer.MAX_VALUE,""),
        PIN_3("Pin 3",0,0,Integer.MAX_VALUE,""), PIN_4("Pin 4",0,0,Integer.MAX_VALUE,""),
        PIN_5("Pin 5",0,0,Integer.MAX_VALUE,""),
        SAT_DECIMALS("Decimals",0,0,5,""), SAT_ZEROS("Trailing zeros",false), SAT_COLORS("Color by amount",false),
        SAT_EMPTY("Empty color",0xffaa2121), SAT_LOW("Low color",0xffff4242), SAT_MEDIUM("Medium color",0xffffff99),
        SAT_HIGH("High color",0xffbaffa1), SAT_HIGHEST("Highest color",0xffdfffdf),
        HP_SHOW_DECIMALS("Show decimals",true), HP_DECIMALS("Decimals",4,1,5,""), HP_GOLDEN("Add golden hearts",false), HP_LABEL("Show label",false),
        RC_DECIMALS("Decimals",2,0,4,""), RC_UNIT("Show \"blocks\"",true), RC_HIDE("Back to 0 after",0,0,30," s"),
        MEDIA_ART("Album art",true), MEDIA_CONCENTRIC("Match corners",true), MEDIA_ART_CORNER("Art corners",6,0,19," px"),
        MEDIA_PREFER("Prefer music apps",true), MEDIA_CLEAN("Clean title",true),
        MEDIA_SCROLL("Title scroll","Loop","Back and forth"), MEDIA_BUTTONS("Button style","Classic","Material"),
        MEDIA_CUTOUT("Cutout play icon",false), MEDIA_SEEK("Seek bar","Below","Above","Hidden"),
        MEDIA_SEEK_WIDTH("Seek bar width",100,10,100,"%"), MEDIA_SEEK_STYLE("Seek bar style","Rounded","Square","Wave"),
        MEDIA_TIMES("Show time",true), MEDIA_ACCENT("Accent",1,0,2,"","Color","Album art","Average"),
        MEDIA_ACCENT_INK("Accent color",0xff7ce0a8), MEDIA_TEXT("Text","Text color","Custom","Album art","Average"),
        MEDIA_TITLE_INK("Title color",0xffffffff), MEDIA_ARTIST_INK("Artist color",0xffffffff), MEDIA_TIME_INK("Time color",0xffffffff),
        MEDIA_SATURATION("Album text saturation",100,0,200,"%"), MEDIA_LIGHTNESS("Album text lightness",0,-100,100,"%"),
        MEDIA_CONTROLS("Own button colors",false), MEDIA_SKIP_INK("Skip buttons",0xffffffff), MEDIA_GLYPH_INK("Play icon",0xff101014),
        MEDIA_BACK("Album art background",false), MEDIA_BLUR("Album art blur",8,0,20," px"), MEDIA_BACK_ALPHA("Album art opacity",100,0,100,"%"),
        MEDIA_CHAT_ONLY("Only with chat open",false), MEDIA_POP("Pop in",true),
        BG_COLOR("Background color",0xff11171a), RADIUS("Corner radius",0,0,12," px"),
        PAD_LEFT("Left padding",3,0,20," px"), PAD_RIGHT("Right padding",3,0,20," px"),
        PAD_TOP("Top padding",2,0,20," px"), PAD_BOTTOM("Bottom padding",2,0,20," px"),
        LINE_GAP("Line spacing",0,0,12," px"), ALIGN("Text alignment","Left","Center","Right"),
        CASE("Letter case","Default","Lower","Upper"), BOLD("Bold",false), ITALIC("Italic",false),
        UNDERLINE("Underline",false), CUSTOM_SHADOW("Custom shadow",false), SHADOW_INK("Shadow color",0xff160e10),
        SHADOW_X("Shadow X",1,-4,4," px"), SHADOW_Y("Shadow Y",1,-4,4," px");
        public final String title,unit;
        public final String[] choices;
        public final int initial,low,high;
        public final boolean color;
        Control(String name,boolean initial){this(name,initial?1:0,0,1,"");}
        Control(String name,int initial){this(name,initial,0,0,"");}
        Control(String name,String... choices){this(name,0,0,choices.length-1,"",choices);}
        Control(String name,int initial,int low,int high,String unit,String... choices){
            this.title=name;this.initial=initial;this.low=low;this.high=high;this.unit=unit;
            this.choices=choices;this.color=low==high;
        }
    }
    private static final Control[] ALL=Control.values();
    private static final Control[][] MENU=new Control[Widget.values().length][];
    private static void group(Widget widget,Control... controls){
        List<Control> options=new ArrayList<>();
        java.util.Collections.addAll(options,controls);
        options.add(Control.BG_COLOR);options.add(Control.RADIUS);
        if(!widget.live)for(int i=Control.PAD_LEFT.ordinal();i<ALL.length;i++)options.add(ALL[i]);
        MENU[widget.ordinal()]=options.toArray(new Control[0]);
    }
    static {
        for(Widget w:Widget.values())group(w);
        group(Widget.MEDIA,range(Control.MEDIA_ART,Control.MEDIA_POP));
        group(Widget.KEYSTROKES,range(Control.KEYS,Control.KEY_ALPHA));
        group(Widget.ARMOR,range(Control.HELMET,Control.PIECE_GAP));
        group(Widget.COORDINATES,range(Control.X_AXIS,Control.PITCH_INK));
        group(Widget.DIRECTION,Control.SHORT,Control.DIAGONAL,Control.BEARING,Control.SHOW_AXIS);
        group(Widget.COMPASS,Control.DIAGONAL,Control.TICKS,Control.HEADING,Control.EDGE,Control.SPAN,Control.MARKER,Control.TICK_INK);
        group(Widget.SPEED,range(Control.VX,Control.PREFIX));
        group(Widget.FPS,Control.GRAPH,Control.GRAPH_WIDTH,Control.GRAPH_HEIGHT,Control.GRAPH_SAMPLES,Control.GRAPH_COLOR,Control.GRAPH_LABELS,Control.RATE,Control.SUFFIX);
        group(Widget.PING,Control.GRAPH,Control.GRAPH_WIDTH,Control.GRAPH_HEIGHT,Control.GRAPH_SAMPLES,Control.GRAPH_COLOR,Control.GRAPH_LABELS,Control.RATE,Control.SUFFIX,Control.PREFIX,Control.SINGLE);
        group(Widget.HEAP,Control.GRAPH,Control.GRAPH_WIDTH,Control.GRAPH_HEIGHT,Control.GRAPH_SAMPLES,Control.GRAPH_COLOR,Control.GRAPH_LABELS,Control.MEMORY,Control.TOTAL,Control.RATE,Control.PREFIX,Control.SUFFIX);
        group(Widget.HELD_COUNT,Control.PIN_1,Control.PIN_2,Control.PIN_3,Control.PIN_4,Control.PIN_5,
            Control.ITEM_NAME,Control.VARIANTS,Control.ONLY_HOTBAR,Control.HIDE_EMPTY,Control.STACK);
        group(Widget.POTIONS,Control.HIDE_EMPTY,Control.PREFIX,Control.ONLY_HOTBAR);
        group(Widget.FREE_SLOTS,Control.HIDE_EMPTY,Control.PREFIX,Control.ONLY_HOTBAR);
        group(Widget.SERVER,Control.SINGLE);
        group(Widget.SATURATION,range(Control.SAT_DECIMALS,Control.SAT_HIGHEST));
        group(Widget.REACH,range(Control.RC_DECIMALS,Control.RC_HIDE));
        group(Widget.HEALTH,range(Control.HP_SHOW_DECIMALS,Control.HP_LABEL));
        for(Widget w:new Widget[]{Widget.SESSION,Widget.ENTITIES,Widget.RESOURCE_PACK,Widget.GAME_CLOCK,Widget.DAY,Widget.CHUNK})group(w,Control.PREFIX);
    }
    private static Control[] range(Control first,Control last){
        return java.util.Arrays.copyOfRange(ALL,first.ordinal(),last.ordinal()+1);
    }
    public static Control[] menu(Widget widget){return MENU[widget.ordinal()];}
    /** The media card starts with its own background: black with corners of four pixels. */
    static int initial(int widget,Control c){
        if(widget==Widget.MEDIA.ordinal()){
            if(c==Control.BG_COLOR)return 0xff000000;
            if(c==Control.RADIUS)return 4;
        }
        return c.initial;
    }
    private final int[] values=new int[ALL.length];
    public void reset(int widget){for(Control c:ALL)values[c.ordinal()]=initial(widget,c);}
    public HudOptions(){for(Control c:ALL)values[c.ordinal()]=c.initial;}
    public int get(Control c){return values[c.ordinal()];}
    public boolean on(Control c){return get(c)!=0;}
    public void set(Control c,int n){
        if(c.color?!StudioColors.valid(n):n<c.low||n>c.high)throw new IllegalArgumentException(c.title);
        values[c.ordinal()]=n;
    }
    public static void validate(Properties p,String prefix,int index){
        for(Control c:MENU[index]){
            String key=prefix+c.name(),s=p.getProperty(key);
            if(s==null)continue;
            int value=Integer.parseInt(s);
            if(c.color?!StudioColors.valid(value):value<c.low||value>c.high)throw new IllegalArgumentException(key);
        }
    }
    public boolean read(Properties p,String prefix,int index){
        boolean dirty=false;
        for(Control c:MENU[index]){
            String s=p.getProperty(prefix+c.name());
            int n=s==null?initial(index,c):Integer.parseInt(s);
            if(n!=get(c)){set(c,n);dirty=true;}
        }
        return dirty;
    }
    public void write(Properties p,String prefix,int index){
        for(Control c:MENU[index]){
            String key=prefix+c.name();
            if(get(c)==initial(index,c))p.remove(key);else p.setProperty(key,Integer.toString(get(c)));
        }
    }
}
