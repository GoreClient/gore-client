package dev.goreclient.port1710.gui;

import gg.gore.menu.AccountReturn;
import gg.gore.menu.GoreTitle;
import gg.gore.menu.Iron;
import gg.gore.menu.LiveAccounts;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.screen.Screen;

/** Who plays, and who else can. Only from the main menu. The launcher keeps every sign-in, this screen only sees names. */
public final class AccountScreen extends IronScreen implements LiveAccounts.Switching {
    private static final float ROW=68;
    private final Screen parent;
    private final Scroll list=new Scroll();
    private boolean failed,leaving;
    private String listed; // the list is read again after an account was added or switched
    private Skins me;

    public AccountScreen(Screen parent){this.parent=parent;ww=640;}
    private boolean live(){return LiveAccounts.available;}
    private boolean active(LiveAccounts.Profile row){return minecraft.getSession().getUuid().replace("-","").equalsIgnoreCase(row.id);}
    private List<LiveAccounts.Profile> others(){
        List<LiveAccounts.Profile> found=new ArrayList<>();
        for(LiveAccounts.Profile row:LiveAccounts.saved)if(!active(row))found.add(row);
        return found;
    }
    @Override float wh(){return live()?118+100+58+ROW*Math.max(2,Math.min(4,others().size()))+16+56+30:380;}
    @Override void back(){if(!leaving)minecraft.openScreen(parent);}
    @Override public void tick(){
        super.tick();
        String now=minecraft.getSession().getUuid();
        if(live()&&!LiveAccounts.busy()&&!now.equals(listed)){LiveAccounts.list(minecraft);listed=now;}
    }
    @Override void before(){
        GoreTitle.backdrop(minecraft);
        me=Skins.self(minecraft);
    }
    @Override void paint(){
        dim(.38f);
        shell("Accounts",0,0,0,0,false);
        close(this::back);
        if(!live()){paintNote();return;}
        float x=wx+36,y=wy+118,w=ww-72;
        Iron.fill(x-3,y-3,82,82,Iron.PIT);
        me.face(x,y,76);
        Iron.text(Iron.fit(minecraft.getSession().getUsername(),w-96,32,Iron.BOLD),x+98,y+24,32,Iron.BOLD,Iron.INK);
        Iron.text("Playing now",x+98,y+56,20,Iron.THIN,Iron.SOFT);

        List<LiveAccounts.Profile> others=others();
        boolean busy=LiveAccounts.busy();
        float top=y+100+42,h=wy+wh-30-56-16-top;
        Iron.text("Other accounts",x,y+100+14,22,Iron.BOLD,Iron.SOFT);
        float rw=others.size()*ROW>h?w-26:w,at=open(list,x,top,rw,h,others.size()*ROW);
        for(int i=0;i<others.size();i++){
            LiveAccounts.Profile one=others.get(i);
            float ry=at+i*ROW;
            boolean hot=!busy&&over(x,ry,rw,ROW-8);
            String key="account"+one.id;
            if(seen(ry,ROW)){
                forge.slot(key,x,ry,rw,ROW-8,16,true,hot);
                Iron.text(one.name,x+22,ry+30,24,Iron.BOLD,busy?Iron.DIM:hot?Iron.LIT:Iron.LABEL);
                if(hot||at(key))Iron.right("Play as",x+rw-22,ry+30,21,Iron.BOLD,Iron.LIT);
            }
            if(!busy)hit(key,x,ry,rw,ROW-8,()->LiveAccounts.select(minecraft,one)).shape(16,true);
        }
        shut(wx+ww-41);
        if(others.isEmpty())Iron.text(busy&&LiveAccounts.message.isEmpty()?"Looking for accounts":"No other accounts yet",x,top+24,20,Iron.THIN,Iron.MUTED);
        String message=LiveAccounts.message;
        float by=wy+wh-30-56,bw=wide("Add account")+20;
        if(busy&&!message.isEmpty())Iron.text(Iron.fit(message,w,21,Iron.BOLD),x,by+28,21,Iron.BOLD,Iron.LABEL);
        else{
            button("add","Add account",x,by,bw,56,21,!busy,()->{if(!LiveAccounts.busy())LiveAccounts.add(minecraft);});
            if(!message.isEmpty())Iron.lines(message,x+bw+20,by+(Iron.width(message,19,Iron.THIN)>w-bw-20?17:28),w-bw-20,19,23,Iron.THIN,Iron.WARN,2);
        }
    }
    /** For a launcher that cannot switch accounts by itself. */
    private void paintNote(){
        float x=wx+36,w=ww-72,by=wy+wh-30-56;
        boolean can=!failed&&AccountReturn.available();
        Iron.lines(can?"Close Minecraft and choose an account in the launcher.":"Open Gore Client, go to Accounts, and choose one before your next game.",
            x,wy+142,w,24,34,Iron.BOLD,Iron.INK,3);
        if(can){
            float bw=word("open","Open accounts",x,by,56,true,()->{
                if(AccountReturn.request()){leaving=true;minecraft.stop();}else failed=true;
            });
            word("stay","Stay here",x+bw+10,by,56,false,this::back);
        }else word("stay","Back",x,by,56,false,this::back);
    }
}
