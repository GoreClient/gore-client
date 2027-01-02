package dev.goreclient.port1710.hud;

import dev.goreclient.port1710.hud.HudProfiles.Widget;
import dev.goreclient.port1710.hud.media.MediaCard;
import dev.goreclient.port1710.studio.StudioTheme;
import dev.goreclient.port1710.studio.StudioColors;
import dev.goreclient.port1710.studio.StudioConfig;
import static dev.goreclient.port1710.hud.HudOptions.Control.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.entity.Entity;

/** Interactive HUD drawings are never baked into the HUD caches. */
final class HudLiveWidgets {
    private static final long[] lastDown = new long[7];
    private static final String[] arrows = {"↑","←","↓","→"};
    private static final String[][] mouseText = new String[2][129];
    static {
        for(int n=0;n<129;n++){mouseText[0][n]=Integer.toString(n);mouseText[1][n]=n+" CPS";}
    }
    private HudLiveWidgets() {}

    static int width(Widget widget) {
        if(widget==Widget.MEDIA)return MediaCard.width(Minecraft.getInstance().textRenderer);
        HudOptions o=StudioConfig.layout(widget).options;
        return widget==Widget.COMPASS?HudWidgetMath.COMPASS_WIDTH:4+3*o.get(KEY_W)+2*o.get(GAP);
    }

    static int height(Widget widget) {
        if(widget==Widget.MEDIA)return MediaCard.height();
        HudOptions o=StudioConfig.layout(widget).options;
        if(widget==Widget.COMPASS)return HudWidgetMath.COMPASS_HEIGHT+(o.on(HEADING)?10:0);
        int rows=(o.on(KEYS)?2:0)+(o.on(BUTTONS)?1:0),space=o.on(SPACE)?1:0;
        return 4+rows*o.get(KEY_H)+space*o.get(SPACE_H)+Math.max(0,rows+space-1)*o.get(GAP);
    }

    static void draw(Minecraft game, TextRenderer font, Widget widget, float delta, int ink, boolean shadow) {
        if(widget==Widget.MEDIA){MediaCard.draw(game,font,StudioConfig.layout(widget));return;}
        HudOptions o=StudioConfig.layout(widget).options;
        if(widget==Widget.COMPASS){
            Entity camera=game==null?null:game.camera;
            compass(font,camera==null?0:HudWidgetMath.heading(camera.lastYaw,camera.yaw,delta),ink,shadow,o);
            return;
        }
        GameOptions keys=game==null?null:game.options;
        boolean input=keys!=null&&game.screen==null&&game.focused;
        long now=System.nanoTime();
        int gap=o.get(GAP),w=o.get(KEY_W),h=o.get(KEY_H),step=w+gap,y=2,total=w*3+gap*2;
        if(o.on(KEYS)){
            key(o,0,font,keys==null?null:keys.forwardKey,"W",2+step,y,w,h,input,ink,shadow,now);
            y+=gap+h;
            key(o,1,font,keys==null?null:keys.leftKey,"A",2,y,w,h,input,ink,shadow,now);
            key(o,2,font,keys==null?null:keys.backKey,"S",2+step,y,w,h,input,ink,shadow,now);
            key(o,3,font,keys==null?null:keys.rightKey,"D",2+2*step,y,w,h,input,ink,shadow,now);
            y+=gap+h;
        }
        if(o.on(BUTTONS)){
            int half=(total-gap)/2;
            for(int side=0;side<2;side++){
                int mode=o.get(KEY_CPS);
                String label=mode==0?null:mouseText[mode==1?1:0][input?ClickRate.GAME.count(game.world,side,now):0];
                key(o,4+side,font,keys==null?null:side==0?keys.attackKey:keys.useKey,label,
                    2+side*(half+gap),y,side==0?half:total-gap-half,h,input,ink,shadow,now);
            }
            y+=gap+h;
        }
        if(o.on(SPACE))key(o,6,font,keys==null?null:keys.jumpKey,"SPACE",2,y,total,o.get(SPACE_H),input,ink,shadow,now);
    }

    private static void key(HudOptions o,int index,TextRenderer font,KeyBinding binding,String label,
                            int x,int y,int w,int h,boolean input,int ink,boolean shadow,long now){
        int code=binding==null?0:binding.getKeyCode();
        boolean down=input&&code!=0&&dev.goreclient.port1710.clips.Replay.pressed(binding);
        if(down)lastDown[index]=now;
        int fade=o.get(FADE);
        float t=down?1:fade==0||!input||lastDown[index]==0?0:Math.max(0,1-(now-lastDown[index])/(fade*1000000f));
        int fill=HudOverlay.blend(StudioColors.argb(o.get(KEY_BG)),StudioColors.argb(o.get(PRESS_BG)),t);
        ink=HudOverlay.blend(ink,StudioColors.argb(o.get(PRESS_TEXT)),t);
        int opacity=o.get(KEY_ALPHA)*255/100;
        if(opacity>0)HudOverlay.box(x,y,w,h,o.get(KEY_RADIUS),opacity<<24|fill&0xffffff);
        if(down)GuiElement.fill(x+2,y+h-1,x+w-2,y+h,StudioTheme.GORE.accent);
        if(index==6&&o.on(JUMP_PULSE)&&down)y--;
        if(index==6&&o.on(SPACE_LINE)){GuiElement.fill(x+w/4,y+h/2,x+w-w/4,y+h/2+1,ink);return;}
        if(index<4&&o.on(ARROWS))label=arrows[index];
        else if(index<4||index==6||label==null)label=binding==null?(label!=null?label:index==4?"LMB":"RMB"):
            code==0?"-":code==-100?"LMB":code==-99?"RMB":GameOptions.getKeyName(code);
        if(label==null||label.isEmpty())label="-";
        if(font.getWidth(label)>w-2)label=font.trim(label,w-2);
        text(font,label,x+(w-font.getWidth(label))/2,y+(h-8)/2,ink,shadow);
    }

    private static void compass(TextRenderer font,double heading,int ink,boolean shadow,HudOptions o){
        int w=HudWidgetMath.COMPASS_WIDTH,center=w/2,base=HudWidgetMath.compassTick(heading);
        int tickColor=StudioColors.argb(o.get(TICK_INK));
        if(o.on(TICKS))GuiElement.fill(4,17,w-4,18,StudioTheme.GORE.controlEdge);
        for(int tick=base-90;tick<=base+105;tick+=15){
            int x=center+(int)Math.round((tick-heading)*(w-8)/o.get(SPAN));
            if(x<4||x>w-5)continue;
            String point=!o.on(DIAGONAL)&&tick%90!=0?"":HudWidgetMath.direction(tick);
            int alpha=o.on(EDGE)?Math.min(255,Math.min(x,w-x)*10):255;
            if(o.on(TICKS))GuiElement.fill(x,17,x+1,point.isEmpty()?21:24,alpha<<24|tickColor&0xffffff);
            int len=font.getWidth(point);
            if(len>0&&x-len/2>=4&&x+(len+1)/2<=w-4)text(font,point,x-len/2,6,alpha<<24|ink&0xffffff,shadow);
        }
        int accent=StudioColors.argb(o.get(MARKER));
        GuiElement.fill(center-2,1,center+3,2,accent);
        GuiElement.fill(center-1,2,center+2,3,accent);
        GuiElement.fill(center,3,center+1,5,accent);
        if(o.on(HEADING)){
            String degrees=HudOverlay.bearing(heading);
            text(font,degrees,center-font.getWidth(degrees)/2,26,ink,shadow);
        }
    }

    private static void text(TextRenderer font, String value, int x, int y, int color, boolean shadow) {
        if (shadow) font.drawWithShadow(value, x, y, color);
        else font.draw(value, x, y, color);
    }
}
