package gg.gore.client.hud;

import static gg.gore.client.hud.HudOptions.Control.*;
import gg.gore.client.hud.HudProfiles.Widget;
import gg.gore.client.studio.StudioColors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.PlayerInfo;

final class MetricGraph {
    private static final MetricHistory[] SERIES=new MetricHistory[Widget.values().length];
    private static java.lang.ref.WeakReference<Object> world=new java.lang.ref.WeakReference<>(null);

    static void sample(Widget widget,HudOptions options,Minecraft game,long now){
        if(world.get()!=game.world){
            world=new java.lang.ref.WeakReference<>(game.world);
            java.util.Arrays.fill(SERIES,null);
        }
        int v,kind=0;
        switch(widget){
            case FPS:v=Minecraft.getCurrentFps();break;
            case PING:
                PlayerInfo p=game.player==null||game.getNetworkHandler()==null||game.isSingleplayer()
                    ?null:game.getNetworkHandler().getOnlinePlayer(game.player.getUuid());
                if(p==null){SERIES[widget.ordinal()]=null;return;}
                v=p.getPing();break;
            case HEAP:
                Runtime vm=Runtime.getRuntime();
                long total=Math.max(1,vm.maxMemory()>>20),used=(vm.totalMemory()-vm.freeMemory())>>20;
                kind=options.get(MEMORY);
                v=(int)(kind==0?used:kind==1?total-used:used*100/total);
                break;
            default:return;
        }
        int index=widget.ordinal();
        MetricHistory chart=SERIES[index];
        if(chart==null)chart=SERIES[index]=new MetricHistory();
        chart.add(v,kind,now);
    }

    static String readout(Widget widget,HudOptions o){
        MetricHistory chart=SERIES[widget.ordinal()];
        if(chart==null)return "--";
        chart.project(o.get(GRAPH_WIDTH),o.get(GRAPH_SAMPLES));
        return chart.readout();
    }

    static void draw(Widget widget,HudOptions o,int x,int y){
        int w=o.get(GRAPH_WIDTH),h=o.get(GRAPH_HEIGHT);
        HudOverlay.box(x,y,w,h,1,0x6610070b);
        MetricHistory chart=SERIES[widget.ordinal()];
        if(chart==null)return;
        chart.prepareBars(w,h,o.get(GRAPH_SAMPLES));
        int color=StudioColors.argb(o.get(GRAPH_COLOR));
        int left=chart.runStart;
        for(int i=0;i<chart.runCount;i++){
            int right=chart.right(i),bar=chart.height(i);
            HudOverlay.box(x+left,y+h-bar,right-left,bar,0,color);
            left=right;
        }
    }
}
