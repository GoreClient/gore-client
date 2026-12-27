package dev.goreclient.port1710.studio;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Mouse;
import org.lwjgl.opengl.Display;
import java.util.ArrayList;
import java.util.List;
import net.java.games.input.Component;
import net.java.games.input.Controller;
import net.java.games.input.RawInputEnvironmentPlugin;

/** Opt-in relative motion only. No replacement of menus, clicks, wheel, or key handling. */
public final class PortRawMouse {
    public static final boolean SUPPORTED=System.getProperty("os.name","").startsWith("Windows")
        && "64".equals(System.getProperty("sun.arch.data.model",""));
    private static final PortMouseDelta delta=new PortMouseDelta();
    private static volatile AxisPair[] devices;
    private static volatile boolean failed;
    private static boolean started, enabled;
    private static long begin;
    private static final class AxisPair {
        final Controller controller;
        final Component x,y;
        AxisPair(Controller c){
            controller=c;
            x=c.getComponent(Component.Identifier.Axis.X);
            y=c.getComponent(Component.Identifier.Axis.Y);
        }
        static AxisPair[] discover(){
            List<AxisPair> result=new ArrayList<>();
            RawInputEnvironmentPlugin plugin=new RawInputEnvironmentPlugin();
            if(plugin.isSupported())for(Controller c:plugin.getControllers()){
                if(c.getType()!=Controller.Type.MOUSE)continue;
                AxisPair a=new AxisPair(c);
                if(a.x==null||a.y==null||!a.x.isRelative()||!a.y.isRelative())continue;
                // 256 events gives a full frame even at 8 kHz / 32 FPS.
                c.setEventQueueSize(256);
                if(c.poll())result.add(a);
            }
            return result.toArray(new AxisPair[0]);
        }
    }
    static void apply(boolean on){
        reset(); enabled=on&&available();
        if(!enabled||started)return;
        started=true;begin=System.nanoTime();
        try{
            // Device discovery is opt-in and off the render thread. Do not create
            // another native JInput queue every time the option is toggled.
            Thread discover=new Thread(()->{
                try{
                    AxisPair[] found=AxisPair.discover();
                    if(found.length==0)failed=true;else devices=found;
                }catch(LinkageError|RuntimeException unavailable){failed=true;}
            },"Gore raw mouse discovery");
            discover.setDaemon(true); discover.start();
        }catch(SecurityException unavailable){failed=true;}
    }
    public static String status(){
        if(!SUPPORTED)return "Unavailable: Windows x64 only. Using vanilla input.";
        if(failed)return "No raw mouse signal. Using vanilla. Reconnect and restart.";
        if(StudioConfig.Mod.RAW.enabled && StudioConfig.Mod.RAW.get(0)!=0)
            return "System scaling selected. Mouse movement uses vanilla input.";
        if(!enabled)return "Use Windows raw movement with your Minecraft sensitivity.";
        return devices==null?"Detecting a raw mouse. Using vanilla for now.":"Raw movement ready. Menus still use vanilla input.";
    }
    public static void reset(){delta.reset();}
    public static boolean available(){return SUPPORTED&&!failed;}
    public static void observe(Minecraft game){
        if(!enabled)return;
        if(failed||devices==null&&System.nanoTime()-begin>5_000_000_000L){fail();return;}
        if(!playing(game))reset();
    }
    private static boolean playing(Minecraft game){
        return game.focused&&game.screen==null&&game.world!=null&&game.player!=null
            &&Display.isActive()&&org.lwjgl.input.Mouse.isGrabbed();
    }
    private static void fail(){
        // Vanilla input for the rest of this session. The player's own switch stays as it was.
        failed=true;enabled=false;reset();
    }
    public static void afterVanilla(Mouse mouse,Minecraft game){
        AxisPair[] sources=devices;
        if(!enabled||failed||sources==null)return;
        if(!playing(game)){reset();return;}
        long dx=0,dy=0;
        try{
            for(AxisPair a:sources){
                if(!a.controller.poll()){fail();return;}
                dx+=(long)a.x.getPollData();
                dy+=(long)a.y.getPollData();
            }
        }catch(RuntimeException|LinkageError failure){fail();return;}
        if(!delta.sample(System.nanoTime(),mouse.x,mouse.y,dx,dy)){fail();return;}
        mouse.x=delta.x;mouse.y=delta.y;
    }
    private PortRawMouse(){}
}
