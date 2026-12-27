package gg.gore.client.gui;

import gg.gore.client.performance.GrassAmount;
import gg.gore.client.performance.WorldScale;
import gg.gore.client.performance.RenderOptions.Startup;
import gg.gore.menu.Iron;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.screen.Screen;
import static gg.gore.client.gui.PerformanceMenu.*;

/** The Video Settings subpage. Changes wait for Apply, on every page together. */
public final class PerformanceScreen extends IronScreen {
    private final Screen parent;
    private final PerformanceMenu menu=new PerformanceMenu();
    private final Scroll list=new Scroll();
    private String error="";

    public PerformanceScreen(Screen parent){this.parent=parent;ww=1000;}
    @Override float wh(){return 740;}
    @Override void back(){minecraft.openScreen(parent);}
    @Override void before(){if(minecraft.world==null)gg.gore.menu.GoreTitle.backdrop(minecraft);}
    @Override String notice(){return error.isEmpty()?super.notice():error;}
    private void apply(){
        boolean rebuild;
        try{rebuild=menu.apply();}
        catch(IOException|SecurityException problem){
            error="Could not save. Your changes are still here, try Apply again.";
            System.err.println("Gore: could not save video settings: "+problem.getMessage());
            return;
        }
        error="";
        if(rebuild&&minecraft.world!=null)minecraft.worldRenderer.reload();
        say("Saved.");
    }
    @Override void paint(){
        dim(.38f);
        shell("Performance",0,0,0,0,false);
        close(this::back);
        float x=wx+28,y=wy+112,bottom=wy+wh-26,w=ww-56-32;
        chips("page",PerformanceMenu.TABS,menu.page,x,y,42,22,18,i->{menu.page=i;list.set(0);});
        List<Row> rows=new ArrayList<>();
        if(menu.page==STARTUP)for(Startup option:Startup.values()){
            boolean renderer=(option==Startup.COMPACT||option==Startup.FRAME_QUEUE)&&!Startup.CELERITAS_RENDERER.enabled();
            String name=option==Startup.FRAME_QUEUE?"Frame queue (test)":option==Startup.DIRECT_WINDOW?"Direct rendering":
                option==Startup.NO_ALPHA_FILL?"Skip alpha fill":option.label;
            Row row=off("start"+option.name(),name,"",renderer?"Not here":option.enabled()?"On":"Off");
            row.plain=true;rows.add(row);
        }else{
            if(menu.page==0)rows.add(choice("worldscale","Lower resolution","For slow graphics cards. The HUD stays sharp. Counts at once.",WorldScale.NAMES,WorldScale.picked(),i->{
                try{WorldScale.pick(i);}catch(IOException|SecurityException problem){error="Could not save. Try again.";}
            }));
            if(menu.page==0&&GrassAmount.offered())rows.add(choice("tallgrass","Tall grass","Less grass gives more FPS in fields. Flowers and crops stay.",GrassAmount.NAMES,GrassAmount.picked(),i->{
                try{GrassAmount.pick(i);}catch(IOException|SecurityException problem){error="Could not save. Try again.";}
            }));
            for(Option option:PAGES[menu.page]){
            String key="option"+option.feature.name(),lock=menu.lock(option.feature);
            rows.add(lock!=null?off(key,option.name,option.help,lock):
                toggle(key,option.name+(menu.changed(option.feature)?" *":""),option.help,menu.value(option.feature),()->{menu.toggle(option.feature);error="";}));
        }
        }
        float top=y+62;
        if(menu.page==STARTUP){
            Iron.text("Change these in the launcher, under Settings. They count from the next start.",x+14,top+10,20,Iron.THIN,Iron.SOFT);
            top+=40;
        }
        float by=bottom-52,at=open(list,x,top,w,by-16-top,height(rows,w)+4)+2;
        paint(rows,x,at,w);
        shut(wx+ww-41);
        int count=menu.count();
        float kx=wx+ww-28;
        if(count>0){
            kx-=wide("Apply")+30;
            button("apply","Apply",kx,by,wide("Apply")+30,52,21,true,this::apply);
            kx-=wide("Undo")+10;
            word("undo","Undo",kx,by,52,false,()->{menu.undo();error="";});
            kx-=wide("Leave without saving")+10;
            word("done","Leave without saving",kx,by,52,false,this::back);
            Iron.text((count==1?"1 change waits":count+" changes wait")+(menu.rebuild()?". The world loads again once":""),x+4,by+26,20,Iron.THIN,Iron.SOFT);
        }else{
            kx-=wide("Done")+30;
            button("done","Done",kx,by,wide("Done")+30,52,21,false,this::back);
        }
    }
}
