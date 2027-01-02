package gg.gore.client.hud;

import gg.gore.client.hud.media.MediaCard;
import gg.gore.client.hud.HudProfiles.Widget;
import gg.gore.client.hud.HudOptions.Control;
import static gg.gore.client.hud.HudOptions.Control.*;
import gg.gore.client.performance.RenderOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;
import gg.gore.client.studio.StudioConfig;
import gg.gore.client.studio.StudioColors;
import gg.gore.client.studio.StudioConfig.Layout;
import gg.gore.client.studio.StudioInput;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.Window;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.entity.living.effect.StatusEffect;
import net.minecraft.entity.living.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.item.PotionItem;

public final class HudOverlay {
    private static long joinedAt;
    private static java.lang.ref.WeakReference<Object> connection = new java.lang.ref.WeakReference<>(null);

    public static void trackSession(Minecraft game) {
        Object handler = game.world == null ? null : game.getNetworkHandler();
        if (handler == connection.get()) return;
        connection = new java.lang.ref.WeakReference<>(handler);
        speedAverage=Double.NaN;
        joinedAt = handler == null ? 0 : System.nanoTime();
    }

    static String compactName(String name) {
        if (name == null) return "";
        String clean = name.replaceAll("§.|[\\p{Cntrl}]", "").trim();
        return clean.codePointCount(0,clean.length()) <= 28 ? clean : clean.substring(0,clean.offsetByCodePoints(0,27)) + "…";
    }
    private static final String[] DIRECTIONS = {
        "South", "Southwest", "West", "Northwest", "North", "Northeast", "East", "Southeast"
    };
    private static final String[] ARMOR_SLOTS = {"Boots", "Leggings", "Chestplate", "Helmet"};
    private Widget[] current;
    private final String[] labels = new String[Widget.values().length];
    private final HudTextBatch.CachedLine[] geometry = new HudTextBatch.CachedLine[labels.length];
    private final HudRowPlan[] prepared = new HudRowPlan[labels.length];
    private final long[] nextSample=new long[labels.length];
    private static double speedAverage=Double.NaN;
    private static long speedSample;
    private static final Control[] AXES={X_AXIS,Y_AXIS,Z_AXIS,YAW,PITCH};
    private static final Control[] AXIS_INK={X_INK,Y_INK,Z_INK,YAW_INK,PITCH_INK};
    private static final Control[] PIECES={BOOTS,LEGS,CHEST,HELMET,MAIN_HAND};
    private static final boolean LISTS = !"false".equals(System.getProperty("gore.performance.overlayList"));
    private int list, generation, scale;
    private TextRenderer font;
    private boolean valid;
    private int layoutRevision, screenWidth, screenHeight;

    public void render(Minecraft game, TextRenderer text) {
        Widget[] active = HudProfiles.get().text();
        if (active.length == 0 || game.options.hideGui || game.options.debugEnabled || game.screen != null || gg.gore.client.clips.Replay.hides(gg.gore.client.clips.Project.MODS)) return;
        Entity camera = game.getCamera();
        if (camera == null || game.world == null) return;
        long now = gg.gore.client.clips.Replay.nanos();
        int revision=0;
        boolean graphicalArmor=false,graphs=false;
        for(Widget widget:active)revision=revision*31+StudioConfig.layout(widget).revision;
        boolean reset=active!=current||layoutRevision!=revision;
        current=active;
        if(reset||gg.gore.client.clips.Replay.active())valid=false;
        for(Widget widget:active){
            int index=widget.ordinal();
            if(widget==Widget.ARMOR)graphicalArmor=armorGraphics(StudioConfig.layout(widget).options);
            HudOptions options=StudioConfig.layout(widget).options;
            graphs|=options.on(GRAPH);
            if(!reset&&widget!=Widget.CPS&&widget!=Widget.HEALTH&&widget!=Widget.REACH&&now-nextSample[index]<0)continue;
            nextSample[index]=now+StudioConfig.layout(widget).options.get(RATE)*1000000L;
            if(options.on(GRAPH))MetricGraph.sample(widget,options,game,now);
            String value=label(widget,game,camera,now);
            if(!value.equals(labels[index])||widget==Widget.ARMOR&&StudioConfig.layout(widget).options.on(DURABILITY)
                ||widget==Widget.SATURATION&&StudioConfig.layout(widget).options.on(SAT_COLORS))valid=false;
            labels[index]=value;
        }
        if (layoutRevision != revision || screenWidth != game.width || screenHeight != game.height) {
            valid = false; layoutRevision = revision; screenWidth = game.width; screenHeight = game.height;
        }
        if (graphs || graphicalArmor || !LISTS || !RenderOptions.Feature.HUD.enabled() || !RenderOptions.Feature.OVERLAY_LIST.enabled()
                || text.getUnicode() || text.isBidirectional()) {
            draw(game, text, active);
            return;
        }
        if (list == 0) list = GL11.glGenLists(1);
        if (list == 0) {
            draw(game, text, active);
            return;
        }
        GlStateManager.enableAlphaTest();
        if (!valid || generation != HudTextBatch.fontGeneration() || font != text || scale != game.options.guiScale) {
            valid = false;
            generation = HudTextBatch.fontGeneration();
            font = text;
            scale = game.options.guiScale;
            GlStateManager.bindTexture(0); // Force the font bind into the list.
            GL11.glNewList(list, GL11.GL_COMPILE);
            try {
                draw(game, text, active);
            } finally {
                GL11.glEndList();
            }
            valid = true;
        }
        GL11.glCallList(list);
        // Display list replay bypasses the Minecraft texture and colour caches.
        GlStateManager.bindTexture(0);
        GlStateManager.color4f(-2, -2, -2, -2);
        GlStateManager.color4f(1, 1, 1, 1);
    }

    private void draw(Minecraft game, TextRenderer text, Widget[] active) {
        Window window = new Window(game);
        try {
            for (Widget widget : active) {
                String label = labels[widget.ordinal()];
                if(label.isEmpty()||gg.gore.client.clips.Replay.hides(widget.name())) continue;
                Layout style=StudioConfig.layout(widget);
                if (compactText(widget, style, label)) {
                    int slot = widget.ordinal();
                    if (geometry[slot] == null) geometry[slot] = new HudTextBatch.CachedLine();
                    int x=Math.min(style.x,Math.max(0,window.getWidth()-text.getWidth(label)));
                    int y=Math.min(style.y,Math.max(0,window.getHeight()-10));
                    geometry[slot].draw(text,label,x,y,game.options.guiScale);
                } else {
                    HudTextBatch.end();
                    drawWidget(game,text,widget,label,window,0,prepared);
                }
            }
        } finally {
            if (RenderOptions.Feature.HUD.enabled()) HudTextBatch.end();
        }
    }

    /** Draw frame-sensitive widgets after either HUD-cache path. */
    public void renderLive(Minecraft game, TextRenderer text, float delta) {
        Widget[] active = HudProfiles.get().live();
        // The media card stays while the chat is open, so its buttons can be clicked.
        boolean chat = game.screen instanceof net.minecraft.client.gui.screen.ChatScreen;
        if (active.length == 0 || game.options.hideGui || game.options.debugEnabled || game.screen != null && !chat
            || game.getCamera() == null || game.world == null || gg.gore.client.clips.Replay.hides(gg.gore.client.clips.Project.MODS)) return;
        Window window = new Window(game);
        for (Widget widget : active) {
            if (gg.gore.client.clips.Replay.hides(widget.name())) continue;
            if (widget == Widget.MEDIA ? !MediaCard.visible(game) : chat) continue;
            drawWidget(game, text, widget, widget.label, window, delta, null);
        }
    }

    public static boolean compactText(Widget widget, Layout style, String label) {
        return !widget.live && !style.options.on(GRAPH) && !(widget==Widget.ARMOR&&armorGraphics(style.options)) && style.scale==100 && style.color==0 && style.background==0 && style.shadow
            && !style.options.on(CUSTOM_SHADOW)&&!style.options.on(DURABILITY)&&!style.options.on(AXIS_COLORS)&&!style.options.on(SAT_COLORS)
            && style.options.get(PAD_LEFT)==3&&style.options.get(PAD_TOP)==2
            && style.options.get(PAD_RIGHT)==3&&style.options.get(PAD_BOTTOM)==2
            && label.indexOf('§')<0&&label.indexOf('\n')<0 && RenderOptions.Feature.HUD.enabled();
    }

    public static int widgetWidth(TextRenderer text, Widget widget, String value) {
        return widgetWidth(text,widget,value,null);
    }

    private static int widgetWidth(TextRenderer text, Widget widget, String value, HudRowPlan plan) {
        if (widget.live) return HudLiveWidgets.width(widget);
        int w=0;
        if (plan != null) {
            for (int i=0; i<plan.lines.length; i++) {
                int width=text.getWidth(plan.lines[i]);
                plan.widths[i]=width;
                w=Math.max(w,width);
            }
        } else {
            for (String line : value.split("\\n",-1)) w=Math.max(w,text.getWidth(line));
        }
        HudOptions o=StudioConfig.layout(widget).options;
        if(widget==Widget.ARMOR&&armorGraphics(o)){
            String[] cells=plan==null?value.split(o.on(ROW)?"   ":"\n"):plan.armorCells;
            w=armorWidth(text,cells,o);
        }
        if(o.on(GRAPH))w=Math.max(w,o.get(GRAPH_WIDTH));
        return w+o.get(PAD_LEFT)+o.get(PAD_RIGHT);
    }

    public static int widgetHeight(Widget widget, String label) {
        if (widget.live) return HudLiveWidgets.height(widget);
        int lines=1;
        for (int i=0;i<label.length();i++) if(label.charAt(i)=='\n') lines++;
        HudOptions o=StudioConfig.layout(widget).options;
        if(widget==Widget.ARMOR&&armorGraphics(o))
            return lines*armorHeight(o)+(lines-1)*(o.get(LINE_GAP)+o.get(PIECE_GAP))+o.get(PAD_TOP)+o.get(PAD_BOTTOM);
        return (o.on(GRAPH)?o.get(GRAPH_HEIGHT)+2+(o.on(GRAPH_LABELS)?10:0):0)+lines*10+(lines-1)*o.get(LINE_GAP)+o.get(PAD_TOP)+o.get(PAD_BOTTOM);
    }

    private static HudRowPlan prepare(Widget widget, Layout style, String label, HudRowPlan[] slots) {
        HudOptions o=style.options;
        if (widget.live) return null;
        boolean retain=slots!=null && label.length()<=2048;
        int index=widget.ordinal();
        HudRowPlan plan=retain ? slots[index] : null;
        if (plan==null) {
            plan=new HudRowPlan();
            if (retain) slots[index]=plan;
        }
        if (widget==Widget.ARMOR && armorGraphics(o)) {
            plan.prepareArmor(label,o.on(ROW));
            return plan;
        }
        plan.prepare(label,(widget==Widget.COORDINATES && o.on(AXIS_COLORS)) ||
                           (widget==Widget.ARMOR && o.on(DURABILITY)));
        return plan;
    }

    private static void drawWidget(Minecraft game, TextRenderer text, Widget widget, String label, Window window, float delta, HudRowPlan[] slots) {
        Layout l=StudioConfig.layout(widget);
        float s=l.scale/100f;
        HudRowPlan plan=prepare(widget,l,label,slots);
        int w=widgetWidth(text,widget,label,plan),h=widgetHeight(widget,label);
        int x=Math.min(l.x,Math.max(0,window.getWidth()-(int)(w*s)));
        int y=Math.min(l.y,Math.max(0,window.getHeight()-(int)(h*s)));
        if(widget==Widget.MEDIA)MediaCard.place(x,y,s);
        drawMeasured(game,text,widget,label,x,y,delta,l,s,w,h,plan);
    }

    /** Share the same content, dimensions, colors and scale with the HUD editor and preview. */
    public static void drawWidgetAt(Minecraft game, TextRenderer text, Widget widget, String label, int x, int y, float delta) {
        Layout l=StudioConfig.layout(widget);
        float s=l.scale/100f;
        HudRowPlan plan=prepare(widget,l,label,null);
        int w=widgetWidth(text,widget,label,plan),h=widgetHeight(widget,label);
        drawMeasured(game,text,widget,label,x,y,delta,l,s,w,h,plan);
    }

    private static void drawMeasured(Minecraft game,TextRenderer text,Widget widget,String label,int x,int y,float delta,Layout l,float s,int w,int h,HudRowPlan plan) {
        GlStateManager.pushMatrix();
        try{
            GlStateManager.translatef(x,y,0);
            GlStateManager.scalef(s,s,1);
            HudOptions o=l.options;
            // The media card draws its own background, with smooth corners.
            if(l.background>0&&widget!=Widget.MEDIA)box(0,0,w,h,o.get(RADIUS),l.background*255/100<<24|StudioColors.argb(o.get(BG_COLOR))&0xffffff);
            int color=widget==Widget.SATURATION&&o.on(SAT_COLORS)?saturationColor(o,gg.gore.client.studio.Saturation.level(game)):StudioColors.argb(l.color);
            if (widget.live) {
                HudLiveWidgets.draw(game,text,widget,delta,color,l.shadow);
                return;
            }
            if(widget==Widget.ARMOR&&armorGraphics(o)){
                drawArmor(game,text,plan.armorCells,l,color,w);
                return;
            }
            if(o.on(GRAPH)){
                int graphX=o.get(PAD_LEFT),graphY=h-o.get(PAD_BOTTOM)-o.get(GRAPH_HEIGHT);
                MetricGraph.draw(widget,o,graphX,graphY);
                if(o.on(GRAPH_LABELS)){
                    String readout=MetricGraph.readout(widget,o);
                    text.draw(text.trim(readout,o.get(GRAPH_WIDTH)),graphX,graphY-10,color);
                }
            }
            int row=o.get(PAD_TOP),index=0;
            boolean axes=widget==Widget.COORDINATES&&o.on(AXIS_COLORS);
            boolean armor=widget==Widget.ARMOR&&o.on(DURABILITY);
            for(int r=0;r<plan.lines.length;r++){
                int left=o.get(PAD_LEFT)+(w-o.get(PAD_LEFT)-o.get(PAD_RIGHT)-plan.widths[r])*o.get(ALIGN)/2;
                String[] runs=plan.runs[r];
                for(int part=0;part<runs.length;part++){
                    String run=runs[part];
                    int ink=axes?axisColor(o,index,color):armor?pieceColor(game,o,index,color):color;
                    if(l.shadow&&o.on(CUSTOM_SHADOW))text.draw(run,left+o.get(SHADOW_X),row+o.get(SHADOW_Y),StudioColors.argb(o.get(SHADOW_INK)));
                    if(l.shadow&&!o.on(CUSTOM_SHADOW))text.drawWithShadow(run,left,row,ink);
                    else text.draw(run,left,row,ink);
                    if(part+1<runs.length)left+=text.getWidth(run)+text.getWidth("   ");
                    index++;
                }
                row+=10+o.get(LINE_GAP);
            }
        }finally{GlStateManager.popMatrix();}
    }

    /** Red when it is gone, green when it is full. */
    /** Up to 0, 5, 10 and 15, and above that. */
    static int saturationColor(HudOptions o,float level){
        return StudioColors.argb(o.get(level<=0?SAT_EMPTY:level<=5?SAT_LOW:level<=10?SAT_MEDIUM:level<=15?SAT_HIGH:SAT_HIGHEST));
    }
    /** Only the number. Goes through the short decimal form, so 14.4 never shows as 14.39999. */
    static String saturationNumber(HudOptions o,float level){
        java.math.BigDecimal n=new java.math.BigDecimal(Float.toString(level)).setScale(o.get(SAT_DECIMALS),java.math.RoundingMode.HALF_EVEN);
        if(!o.on(SAT_ZEROS))n=n.signum()==0?java.math.BigDecimal.ZERO:n.stripTrailingZeros();
        return n.toPlainString();
    }
    static void box(int x,int y,int w,int h,int radius,int color){
        int r=Math.min(radius,Math.min(w,h)/2);
        if(h>2*r)GuiElement.fill(x,y+r,x+w,y+h-r,color);
        for(int i=0;i<r;i++){
            double distance=r-i-0.5;
            int inset=r-(int)Math.round(Math.sqrt(r*r-distance*distance));
            GuiElement.fill(x+inset,y+i,x+w-inset,y+i+1,color);
            GuiElement.fill(x+inset,y+h-i-1,x+w-inset,y+h-i,color);
        }
    }
    static int blend(int a,int b,float amount){
        int t=Math.max(0,Math.min(256,Math.round(amount*256)));
        int rb=((a&0xff00ff)*(256-t)+(b&0xff00ff)*t)>>>8&0xff00ff;
        int green=((a&0xff00)*(256-t)+(b&0xff00)*t)>>>8&0xff00;
        return 0xff000000|rb|green;
    }
    static String bearing(double yaw){return Math.floorMod(Math.round(yaw)+180,360)+"°";}
    private static int axisColor(HudOptions o,int index,int fallback){
        for(int i=0;i<AXES.length;i++)if(o.on(AXES[i])&&index--==0)return StudioColors.argb(o.get(AXIS_INK[i]));
        return fallback;
    }
    private static String coordinates(HudOptions o,Entity camera){
        StringBuilder b=new StringBuilder();
        for(Control axis:AXES){
            if(!o.on(axis))continue;
            if(b.length()>0)b.append(o.on(STACK)?"\n":"   ");
            if(o.on(LABELS))b.append(axis.title).append(' ');
            switch(axis){
                case X_AXIS:b.append((int)Math.floor(camera.x));break;
                case Y_AXIS:b.append((int)Math.floor(camera.y));break;
                case Z_AXIS:b.append((int)Math.floor(camera.z));break;
                case YAW:b.append(Math.floorMod(Math.round(camera.yaw)+180,360)-180).append('°');break;
                case PITCH:b.append(Math.round(camera.pitch)).append('°');break;
                default:break;
            }
        }
        if(o.on(FACING)){
            if(b.length()>0)b.append(o.on(STACK)?"\n":"   ");
            b.append(DIRECTIONS[(int)Math.floor(camera.yaw/45.0+0.5)&7]);
        }
        return b.toString();
    }
    public static String label(Widget widget,Minecraft game,Entity camera,long now){
        HudOptions o=StudioConfig.layout(widget).options;
        String value=rawLabel(widget,game,camera,now,o);
        if(value.isEmpty()||widget.live)return value;
        if(o.get(CASE)==1)value=value.toLowerCase(java.util.Locale.ROOT);
        if(o.get(CASE)==2)value=value.toUpperCase(java.util.Locale.ROOT);
        if(!o.on(BOLD)&&!o.on(ITALIC)&&!o.on(UNDERLINE))return value;
        String prefix=(o.on(BOLD)?"§l":"")+(o.on(ITALIC)?"§o":"")+(o.on(UNDERLINE)?"§n":"");
        if(o.on(AXIS_COLORS)||o.on(DURABILITY)||widget==Widget.ARMOR&&armorGraphics(o))value=value.replace("   ","   "+prefix);
        return prefix+value.replace("\n","\n"+prefix);
    }
    /** The words alone, without the style, for a clip. */
    public static String said(Widget widget,Minecraft game,Entity camera,long now){return rawLabel(widget,game,camera,now,StudioConfig.layout(widget).options);}
    private static String rawLabel(Widget widget,Minecraft game,Entity camera,long now,HudOptions o){
        String then=gg.gore.client.clips.Replay.hud(widget.name());
        if(then!=null)return then;
        int slots=o.on(ONLY_HOTBAR)?9:36;
        switch (widget) {
            case FPS:
                return Minecraft.getCurrentFps()+(o.on(SUFFIX)?" FPS":"");
            case COORDINATES:
                return coordinates(o,camera);
            case DIRECTION:
                int index=o.on(DIAGONAL)?(int)Math.floor(camera.yaw/45.0+0.5)&7:2*((int)Math.floor(camera.yaw/90.0+0.5)&3);
                String direction=o.on(SHORT)?HudWidgetMath.direction(index*45):DIRECTIONS[index];
                if(o.on(SHOW_AXIS))direction+="  "+DIRECTION_AXES[index];
                return direction+(o.on(BEARING)?"  "+bearing(camera.yaw):"");
            case HEAP:
                Runtime vm=Runtime.getRuntime();
                long used=(vm.totalMemory()-vm.freeMemory())>>20,total=Math.max(1,vm.maxMemory()>>20);
                int mode=o.get(MEMORY);
                String memory=Long.toString(mode==0?used:mode==1?total-used:used*100/total);
                if(mode==2&&o.on(SUFFIX))memory+="%";
                if(o.on(TOTAL))memory+="/"+total;
                if(o.on(SUFFIX)&&(mode!=2||o.on(TOTAL)))memory+=" MiB";
                return (o.on(PREFIX)?mode==1?"Free  ":"Heap  ":"")+memory;
            case PING:
                if(game.isSingleplayer()&&!o.on(SINGLE))return "";
                ClientPlayNetworkHandler handler = game.getNetworkHandler();
                PlayerInfo player = handler != null && game.player != null && !game.isSingleplayer()
                    ? handler.getOnlinePlayer(game.player.getUuid()) : null;
                return (o.on(PREFIX)?"Ping  ":"")+(player==null?"—":player.getPing()+(o.on(SUFFIX)?" ms":""));
            case CPS:
                Layout cps=StudioConfig.layout(widget);
                return ClickRate.GAME.label(game.world,now,cps.format,cps.divider,cps.hideSeconds,cps.caption);
            case SATURATION:
                float sat=gg.gore.client.studio.Saturation.level(game);
                String number=String.format(java.util.Locale.ROOT,"%.1f",sat);
                String bars="||||||||||".substring(0,Math.max(0,Math.min(10,Math.round(sat/2))));
                int format=StudioConfig.layout(widget).format;
                if(format==3)return saturationNumber(o,sat);
                return format==0?"Sat "+number:format==1?"Sat "+bars:"Sat "+bars+"  "+number;
            case EFFECTS:
                if(game.player==null || game.player.getStatusEffects().isEmpty())return "";
                StringBuilder effects=new StringBuilder();
                for(StatusEffectInstance effect:game.player.getStatusEffects()){
                    if(effects.length()>0)effects.append('\n');
                    effects.append(I18n.translate(effect.getName()));
                    if(effect.getAmplifier()>0)effects.append(" ").append(effect.getAmplifier()+1);
                    if(StudioConfig.layout(widget).format!=1)effects.append("  ").append(StatusEffect.getDurationString(effect));
                }
                return effects.toString();
            case POTIONS:
                // What a fight is healed with: splash potions, or soup.
                int count=0,soup=0;
                if(game.player!=null)for(int i=0;i<slots;i++){
                    ItemStack stack=game.player.inventory.getItem(i);
                    if(stack==null)continue;
                    if(stack.getItem()==net.minecraft.item.Items.MUSHROOM_STEW)soup+=stack.size;
                    else if(stack.getItem() instanceof PotionItem && PotionItem.isSplashPotion(stack.getDamage()))count+=stack.size;
                }
                return o.on(HIDE_EMPTY)&&count+soup==0?"":(o.on(PREFIX)?count==0&&soup>0?"Soup  ":"Potions  ":"")+(count+soup);
            case SPRINT:
                return StudioInput.sprint?"Sprint  Toggled":game.player!=null && game.player.isSprinting()?"Sprint  Held":"Sprint  Off";
            case ARMOR:
                return armorStatus(game, StudioConfig.layout(widget).format);
            case SPEED:
                double dx=game.player!=null&&o.on(VX)?game.player.x-game.player.lastX:0;
                double dy=game.player!=null&&o.on(VY)?game.player.y-game.player.lastY:0;
                double dz=game.player!=null&&o.on(VZ)?game.player.z-game.player.lastZ:0;
                double raw=HudWidgetMath.horizontalSpeedTenths(Math.hypot(dx,dy),dz);
                double decay=o.get(SMOOTH)/100.0;
                if(Double.isNaN(speedAverage)||now-speedSample>1000000000L||decay==0)speedAverage=raw;
                else if(now!=speedSample)speedAverage+=(raw-speedAverage)*(1-decay);
                speedSample=now;
                int unit=o.get(UNITS);
                long speed=Math.round(speedAverage*(unit==0?1:unit==1?3.6:2.236936));
                return (o.on(PREFIX)?"Speed  ":"")+(speed/10)+"."+(speed%10)+(o.on(SUFFIX)?" "+UNITS.choices[unit]:"");
            case BIOME:
                return game.world == null || camera == null ? "Biome" : game.world.getBiome(
                    new net.minecraft.util.math.BlockPos(camera.x,camera.y,camera.z)).name;
            case ENTITIES:
                return (o.on(PREFIX)?"Entities  ":"") + (game.world == null ? 0 : game.world.entities.size());
            case CLOCK:
                java.time.LocalTime local = java.time.LocalTime.now();
                return HudWidgetMath.clock(local.getHour(),local.getMinute(),local.getSecond(),StudioConfig.layout(widget).format);
            case CUSTOM_TEXT: case CUSTOM_TEXT_2: case CUSTOM_TEXT_3: case CUSTOM_TEXT_4:
            case CUSTOM_TEXT_5: case CUSTOM_TEXT_6: case CUSTOM_TEXT_7: case CUSTOM_TEXT_8:
                return StudioConfig.layout(widget).caption;
            case PARTY:
                return gg.gore.client.party.Party.hudText();
            case DAY:
                return (o.on(PREFIX)?"Day  ":"")+Math.floorDiv(game.world==null?0L:game.world.getTimeOfDay(),24000L);
            case CHUNK:
                int blockX=(int)Math.floor(camera.x),blockZ=(int)Math.floor(camera.z);
                return (o.on(PREFIX)?"Chunk  ":"")+(blockX>>4)+"  "+(blockZ>>4)+"  ("+(blockX&15)+", "+(blockZ&15)+")";
            case GAME_CLOCK:
                long ticks = game.world == null ? 0 : game.world.getTimeOfDay();
                int minutes = (int)((Math.floorMod(ticks,24000L) + 6000) % 24000 * 60 / 1000);
                return (o.on(PREFIX)?"World  ":"") + HudWidgetMath.clock(minutes/60,minutes%60,0,StudioConfig.layout(widget).format&1);
            case SESSION:
                long elapsed = joinedAt == 0 ? 0 : Math.max(0, (now - joinedAt) / 1000000000L);
                return (o.on(PREFIX)?"Play time  ":"") + HudWidgetMath.elapsed(elapsed,StudioConfig.layout(widget).format==0);
            case SERVER:
                return game.isIntegratedServerRunning() ? (o.on(SINGLE)?"Singleplayer":"") : game.getCurrentServerEntry() == null
                    ? "Multiplayer" : compactName(game.getCurrentServerEntry().name);
            case RESOURCE_PACK:
                java.util.List<String> packs = game.options.resourcePacks;
                return (o.on(PREFIX)?"Pack  ":"") + (packs == null || packs.isEmpty() ? "Default" : compactName(packs.get(packs.size()-1)));
            case HELD_COUNT:
                if(game.player!=null&&PinnedItems.active(o))return PinnedItems.counts(game,o,slots);
                ItemStack held = game.player == null ? null : game.player.getItemInHand();
                if (held == null) return "";
                int items = 0;
                for (int slot=0;slot<slots;slot++) {
                    ItemStack stack = game.player.inventory.getItem(slot);
                    if(stack != null && stack.getItem() == held.getItem() && (!o.on(VARIANTS)||stack.getDamage()==held.getDamage())) items += stack.size;
                }
                return (o.on(ITEM_NAME)?compactName(held.getHoverName())+"  ":"")+items;
            case FREE_SLOTS:
                int empty = 0;
                if(game.player != null) for(int slot=0;slot<slots;slot++) if(game.player.inventory.getItem(slot)==null) empty++;
                return o.on(HIDE_EMPTY)&&empty==0?"":(o.on(PREFIX)?"Free slots  ":"")+empty+"/"+slots;
            case HEALTH:
                return game.player==null?"":HealthNumber.text(game.player.getHealth(),game.player.getAbsorption(),
                    o.on(HP_SHOW_DECIMALS)?o.get(HP_DECIMALS):0,o.on(HP_GOLDEN),o.on(HP_LABEL));
            case REACH:
                return Reach.text(now,o.get(RC_DECIMALS),o.on(RC_UNIT),o.get(RC_HIDE));
            case KEYSTROKES:
            case COMPASS:
            case MEDIA:
                // Geometry and live state are rendered separately, never formatted as a cached label.
                return widget.label;
            default:
                throw new AssertionError(widget);
        }
    }

    private static final String[] DIRECTION_AXES={"+Z","-X +Z","-X","-X -Z","-Z","+X -Z","+X","+X +Z"};
    private static final int[] ORDER={3,2,1,0,4};

    private static ItemStack piece(Minecraft game,HudOptions o,int index){
        if(game==null||game.player==null||!o.on(PIECES[index]))return null;
        return index==4?game.player.getItemInHand():game.player.inventory.getArmor(index);
    }
    private static int pieceColor(Minecraft game,HudOptions o,int index,int fallback){
        for(int n=0;n<ORDER.length;n++){
            ItemStack stack=piece(game,o,ORDER[o.on(REVERSE)?4-n:n]);
            if(stack==null||stack.size<=0||index--!=0)continue;
            int max=stack.getMaxDamage();
            if(!stack.isDamageable()||max<=0)return fallback;
            return blend(StudioColors.argb(o.get(LOW_COLOR)),StudioColors.argb(o.get(FULL_COLOR)),
                HudWidgetMath.remaining(max,stack.getDamage())/(float)max);
        }
        return fallback;
    }
    private static boolean armorGraphics(HudOptions o){
        return o.on(ARMOR_ICONS)||o.on(ARMOR_BARS);
    }

    private static int armorHeight(HudOptions o){
        return (o.on(ARMOR_ICONS)?16:10)+(o.on(ARMOR_BARS)?o.get(BAR_HEIGHT)+2:0);
    }

    private static int cellWidth(TextRenderer font,String run,HudOptions o){
        int width=o.on(ARMOR_ICONS)?16:0;
        if(width==0||!o.on(ICON_ONLY))width+=(width==0?0:3)+font.getWidth(run);
        return o.on(ARMOR_BARS)?Math.max(width,o.get(BAR_WIDTH)):width;
    }

    private static int armorWidth(TextRenderer font,String[] cells,HudOptions o){
        int width=0;
        for(String run:cells){
            int size=cellWidth(font,run,o);
            width=o.on(ROW)?width+size+(width==0?0:o.get(PIECE_GAP)):Math.max(width,size);
        }
        return width;
    }

    private static ItemStack visiblePiece(Minecraft game,HudOptions o,int index){
        for(int n=0;n<ORDER.length;n++){
            ItemStack item=piece(game,o,ORDER[o.on(REVERSE)?4-n:n]);
            if(item!=null&&item.size>0&&index--==0)return item;
        }
        return null;
    }

    private static void drawArmor(Minecraft game,TextRenderer font,String[] runs,Layout layout,int color,int width){
        HudOptions o=layout.options;
        boolean row=o.on(ROW),icons=o.on(ARMOR_ICONS),hide=icons&&o.on(ICON_ONLY);
        int left=o.get(PAD_LEFT),top=o.get(PAD_TOP),height=armorHeight(o);
        boolean depth=GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blendOn=GL11.glIsEnabled(GL11.GL_BLEND);
        boolean lighting=GL11.glIsEnabled(GL11.GL_LIGHTING);
        boolean rescale=GL11.glIsEnabled(0x803A);
        try{
            for(int index=0;index<runs.length;index++){
                String run=runs[index];
                ItemStack item=visiblePiece(game,o,index);
                boolean arrows=item==null&&o.on(ARROWS_LEFT)&&index==runs.length-1;
                if(arrows&&icons)item=new ItemStack(net.minecraft.item.Items.ARROW);
                int cell=cellWidth(font,run,o);
                int x=row?left:left+(width-left-o.get(PAD_RIGHT)-cell)*o.get(ALIGN)/2;
                int ink=o.on(DURABILITY)?pieceColor(game,o,index,color):color;
                if(icons&&item!=null){
                    GlStateManager.enableDepthTest();
                    GlStateManager.enableRescaleNormal();
                    GlStateManager.color4f(1,1,1,1);
                    net.minecraft.client.render.platform.Lighting.turnOnGui();
                    try{
                        game.getItemRenderer().renderGuiItem(item,x+(hide?(cell-16)/2:0),top);
                    }finally{
                        net.minecraft.client.render.platform.Lighting.turnOff();
                        GlStateManager.disableDepthTest();
                        GlStateManager.color4f(1,1,1,1);
                    }
                }
                if(!hide||arrows||item==null){
                    String label=hide&&arrows?run.substring(run.lastIndexOf(' ')+1):run;
                    int tx=hide&&arrows?x+cell-font.getWidth(label):x+(icons&&item!=null?19:0);
                    int ty=top+(hide&&arrows?8:icons?4:0);
                    if(layout.shadow&&o.on(CUSTOM_SHADOW))
                        font.draw(label,tx+o.get(SHADOW_X),ty+o.get(SHADOW_Y),StudioColors.argb(o.get(SHADOW_INK)));
                    if(layout.shadow&&!o.on(CUSTOM_SHADOW))font.drawWithShadow(label,tx,ty,ink);
                    else font.draw(label,tx,ty,ink);
                }
                if(o.on(ARMOR_BARS)&&item!=null&&item.isDamageable()&&item.getMaxDamage()>0){
                    int max=item.getMaxDamage();
                    float remaining=HudWidgetMath.remaining(max,item.getDamage())/(float)max;
                    int filled=Math.round(cell*remaining),bottom=top+height;
                    int bar=blend(StudioColors.argb(o.get(LOW_COLOR)),StudioColors.argb(o.get(FULL_COLOR)),remaining);
                    GuiElement.fill(x,bottom-o.get(BAR_HEIGHT),x+cell,bottom,0xb0100d10);
                    if(filled>0)GuiElement.fill(x,bottom-o.get(BAR_HEIGHT),x+filled,bottom,bar);
                }
                if(row)left+=cell+o.get(PIECE_GAP);
                else top+=height+o.get(PIECE_GAP)+o.get(LINE_GAP);
            }
        }finally{
            if(depth)GlStateManager.enableDepthTest();else GlStateManager.disableDepthTest();
            if(blendOn)GlStateManager.enableBlend();else GlStateManager.disableBlend();
            if(!rescale)GlStateManager.disableRescaleNormal();
            if(lighting)net.minecraft.client.render.platform.Lighting.turnOnGui();
            GlStateManager.color4f(1,1,1,1);
        }
    }

    private static String armorStatus(Minecraft game, int format) {
        if (game.player == null) return "";
        HudOptions o=StudioConfig.layout(Widget.ARMOR).options;
        StringBuilder status=new StringBuilder();
        String separator=o.on(ROW)?"   ":"\n";
        for(int n=0;n<ORDER.length;n++){
            int i=ORDER[o.on(REVERSE)?4-n:n];
            ItemStack stack=piece(game,o,i);
            if(stack==null||stack.size<=0)continue;
            if(status.length()>0)status.append(separator);
            if(o.on(SLOT_NAME))status.append(i==4?"Hand":ARMOR_SLOTS[i]).append("  ");
            int max = stack.getMaxDamage();
            if (!stack.isDamageable() || max <= 0) {
                status.append('-');
                continue;
            }
            int left = HudWidgetMath.remaining(max, stack.getDamage());
            if (format != 1) status.append(left).append('/').append(max);
            if (format == 2) status.append("  ");
            if (format != 0) status.append(HudWidgetMath.percent(max,left)).append('%');
        }
        if(o.on(ARROWS_LEFT)){
            int arrows=0;
            for(int slot=0;slot<36;slot++){
                ItemStack stack=game.player.inventory.getItem(slot);
                if(stack!=null&&stack.getItem()==net.minecraft.item.Items.ARROW)arrows+=stack.size;
            }
            if(status.length()>0)status.append(separator);
            if(o.on(SLOT_NAME))status.append("Arrows  ");
            status.append(arrows);
        }
        return status.toString();
    }
}
