package gg.gore.client.gui;

import gg.gore.client.studio.PackProfiles;
import gg.gore.menu.Iron;
import gg.gore.menu.PackFolders;
import gg.gore.menu.PackPreview;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.gui.screen.ResourcePacksScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.resource.pack.ResourcePacks;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

/**
 * Resource packs: all of them on the left, the ones in use on the right. Nothing changes in the game before Apply.
 * The left side can show the packs of other clients on this PC too. Choosing one of those copies it into Gore's folder.
 */
final class PackLibraryScreen extends IronScreen {
    private static final float TILE=100,STEP=108,WIDE=568;
    private final Screen parent;
    /** Names, the winning pack first. */
    private final List<String> selected=new ArrayList<>(),available=new ArrayList<>();
    private final Map<String,ResourcePacks.Entry> known=new HashMap<>();
    private final Map<String,Integer> pictures=new HashMap<>();
    private final Scroll all=new Scroll(),used=new Scroll();
    private List<String> live=new ArrayList<>();
    private int slot=1,drag=-1;
    /** The left side: 0 Gore's packs and the folders between them, 1 the other clients, 2 the folders and packs of {@link #client}. */
    private int view;
    private PackFolders.Client client;
    /** Folders in Gore's own pack folder. */
    private List<String> sorted=new ArrayList<>();
    /** The pack that is looked at closely, its name and its picture on the graphics card. */
    private PackPreview preview;
    private String previewName="";
    private Runnable previewUse;
    private int previewPicture;
    private final Set<String> coming=new HashSet<>();
    /** Names of packs that were copied, after a +, or that could not be, after a -. */
    private final Queue<String> came=new ConcurrentLinkedQueue<>();
    private final Map<PackFolders.Pack,Integer> theirs=new HashMap<>();
    private float grabbed;
    private boolean opened,confirm,warned,matched;
    private List<String> beforeOnline;
    PackLibraryScreen(Screen parent){this(parent,null);}
    PackLibraryScreen(Screen parent,String firstMessage){
        this.parent=parent;
        if(firstMessage!=null)say(firstMessage);
    }
    @Override public void init(){
        super.init();
        minecraft.getResourcePacks().load();
        live=livePacks();
        syncActivePacks(live);
        updateList();
        sorted=PackFolders.sorted(minecraft.getResourcePacks().getDirectory());
        PackFolders.start(minecraft.getResourcePacks().getDirectory(),8);
        if(!matched){matched=true;matching();}
    }
    private List<String> livePacks(){
        List<String> active=new ArrayList<>();
        for(ResourcePacks.Entry entry:minecraft.getResourcePacks().getApplied())active.add(entry.getName());
        Collections.reverse(active); // match the library's top-wins display order
        return active;
    }
    private void syncActivePacks(List<String> active){
        boolean changedOnline=beforeOnline!=null&&!beforeOnline.equals(active);
        beforeOnline=null;
        if(!opened||changedOnline){
            opened=true;
            selected.clear();
            selected.addAll(active);
            used.set(0);drag=-1;confirm=false;
            if(changedOnline)say("Online packs changed the order.");
        }
    }
    private void online(){
        if(!PacksBrowser.available()){say(PacksBrowser.unavailableMessage());return;}
        beforeOnline=livePacks();
        if(!PacksBrowser.open(minecraft,this)){
            beforeOnline=null;
            say("Online packs could not open. Your own packs still work.");
        }
    }
    private void folder(){
        boolean other=view==2;
        java.io.File dir=other&&!client.folders.isEmpty()?client.opens():minecraft.getResourcePacks().getDirectory();
        if(dir==null){say(shown(client.name)+" has no pack folder for 1.8.9 here.");return;}
        try{PackFolders.open(dir);say(other?"Opened "+shown(client.name)+".":"Put packs in the folder, then press F5 here.");}
        catch(Exception|LinkageError wrong){say("Could not open "+dir.getAbsolutePath());}
    }
    private void refresh(){
        minecraft.getResourcePacks().load();
        updateList();
        sorted=PackFolders.sorted(minecraft.getResourcePacks().getDirectory());
    }
    // ---- packs of other clients

    private void show(int next,PackFolders.Client which){view=next;client=which;all.set(0);}
    private boolean mine(){
        PackFolders.Client top=client;
        while(top.parent!=null)top=top.parent;
        return top.name.isEmpty();
    }
    private void up(){
        if(view==1)show(0,null);
        else if(client.parent!=null&&!client.parent.name.isEmpty())show(2,client.parent);
        else show(client.parent==null&&!mine()?1:0,null);
    }
    private void row(String key,String icon,String title,String help,float x,float ty,Runnable run){
        boolean hot=over(x,ty,WIDE,TILE);
        if(seen(ty,TILE)){
            tile(key,null,icon,title,help,x,ty,false,hot);
            Iron.icon("back",x+WIDE-52,ty+39,22,hot?Iron.LIT:Iron.MUTED,180);
        }
        hit(key,x,ty,WIDE,TILE,run).shape(18,false);
    }
    private void open(PackFolders.Client one,float x,float ty){
        row("client:"+one.name,one.parent==null?"grid":"folder",one.parent==null?one.name:shown(one.name),PackFolders.holds(one),x,ty,()->show(2,one));
    }
    private void open(String name,float x,float ty){
        PackFolders.Client one=PackFolders.mine(name);
        row("mine:"+name,"folder",name,one==null?"Reading...":PackFolders.holds(one),x,ty,()->{
            PackFolders.Client now=PackFolders.mine(name);
            if(now==null)say("Still reading that folder.");
            else show(2,now);
        });
    }
    // ---- a closer look at one pack

    private void look(java.io.File file,String name,Runnable use){
        lookAway();
        preview=PackPreview.of(file);previewName=shown(name);previewUse=use;
    }
    private void lookAway(){
        preview=null;previewUse=null;
        if(previewPicture!=0)GL11.glDeleteTextures(previewPicture);
        previewPicture=0;
    }
    /** The eye at the end of a pack. */
    private void eye(String key,float x,float ty,Runnable look){
        if(seen(ty,TILE))forge.ghost("eye:"+key,"modFREELOOK",x+WIDE-112,ty+28,44,26,Iron.MUTED,over(x+WIDE-112,ty+28,44,44),false);
        hit("eye:"+key,x+WIDE-112,ty+28,44,44,look).quiet();
    }
    private void paintPreview(){
        float w=PackPreview.W+56,h=PackPreview.H+172,x=wx+(ww-w)/2,y=wy+(wh-h)/2;
        dim(.55f);
        hit("preview:out",-9999,-9999,99999,99999,this::lookAway).quiet();
        hit("preview:in",x,y,w,h,null).quiet();
        Iron.window(x,y,w,h,24,74,0,0,0,0);
        Iron.text(Iron.fit(previewName,w-120,26,Iron.BOLD),x+28,y+38,26,Iron.BOLD,Iron.INK);
        ghost("preview:close","close",null,x+w-64,y+14,46,26,Iron.MUTED,false,this::lookAway);
        float py=y+90;
        Iron.fill(x+20,py-8,w-40,PackPreview.H+16,Iron.PIT);
        if(previewPicture!=0)Iron.image(previewPicture,x+28,py,PackPreview.W,PackPreview.H,0,0,1,1,true);
        else Iron.text(preview.broken?"This pack could not be read.":"Reading the pack...",x+44,py+34,20,Iron.THIN,Iron.SOFT);
        float by=y+h-62;
        if(previewUse!=null){
            String use="Use this pack";
            button("preview:use",use,x+w-28-wide(use)-20,by,wide(use)+20,46,21,true,()->{Runnable run=previewUse;lookAway();run.run();});
        }
    }
    private void take(PackFolders.Pack pack){
        if(selected.contains(pack.name)){say("That pack is in use already.");return;}
        if(known.containsKey(pack.name)){add(pack.name);say("Press Apply to use it.");return;}
        if(!coming.add(pack.name))return;
        say("Copying "+shown(pack.name)+"...");
        java.io.File into=minecraft.getResourcePacks().getDirectory();
        Thread copy=new Thread(()->{
            try{PackFolders.copy(pack,into);came.add("+"+pack.name);}
            catch(java.io.IOException|RuntimeException wrong){came.add("-"+pack.name);}
        },"Gore pack copy");
        copy.setDaemon(true);copy.start();
    }
    private void arrived(){
        for(String one;(one=came.poll())!=null;){
            String name=one.substring(1);
            coming.remove(name);
            if(one.charAt(0)=='+'){
                refresh();
                if(known.containsKey(name)){
                    if(!selected.contains(name))add(name);
                    say("Copied "+shown(name)+". Press Apply to use it.");
                    continue;
                }
            }
            say("Could not copy "+shown(name)+".");
        }
    }
    private void forget(){
        for(int id:theirs.values())if(id!=0)GL11.glDeleteTextures(id);
        theirs.clear();
    }
    @Override public void removed(){super.removed();forget();lookAway();}
    private static String names(List<PackFolders.Client> all){
        StringBuilder s=new StringBuilder();
        for(PackFolders.Client one:all)s.append(s.length()==0?"":", ").append(one.name);
        return s.toString();
    }
    private static String shown(String name){
        return (name.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")?name.substring(0,name.length()-4):name).replaceAll("§.","");
    }
    private void updateList(){
        available.clear();known.clear();pictures.clear();
        for(ResourcePacks.Entry e:minecraft.getResourcePacks().getAvailable()){
            known.put(e.getName(),e);
            if(!selected.contains(e.getName()))available.add(e.getName());
        }
        available.sort(String.CASE_INSENSITIVE_ORDER);
        confirm=false;warned=false;
    }
    /** The set that is on now. */
    private void matching(){
        for(int i=1;i<=4;i++)try{
            if(live.equals(PackProfiles.load(i))){slot=i;return;}
        }catch(Exception unreadable){/* it says so when it is chosen */}
    }
    private void profile(boolean save){
        try{
            if(save){
                if(!confirm&&PackProfiles.load(slot)!=null){
                    confirm=true;say("Press Replace to put these packs in set "+slot+".");return;
                }
                PackProfiles.save(slot,selected);
                say("Saved set "+slot+".");
            }else{
                List<String> names=PackProfiles.load(slot);
                if(names==null){say("Set "+slot+" is empty. Press Save to keep the packs in use in it.");return;}
                int all=names.size();
                names.removeIf(name->!known.containsKey(name));
                selected.clear();selected.addAll(names);used.set(0);
                updateList();
                if(selected.equals(live))say("Set "+slot+" is on.");
                else apply();
                if(names.size()<all)say("Set "+slot+": "+(all-names.size()==1?"1 pack is":(all-names.size())+" packs are")+" gone, the others are on.");
                return;
            }
            updateList();
        }catch(Exception e){say("Could not read or save that set.");}
    }
    private void install(List<ResourcePacks.Entry> order){
        minecraft.getResourcePacks().apply(order);
        minecraft.options.resourcePacks.clear();
        minecraft.options.incompatibleResourcePacks.clear();
        for(ResourcePacks.Entry e:order){
            minecraft.options.resourcePacks.add(e.getName());
            if(e.getFormat()!=1)minecraft.options.incompatibleResourcePacks.add(e.getName());
        }
        minecraft.reloadResources();
        if(!minecraft.getResourcePacks().getApplied().equals(order))throw new IllegalStateException();
        minecraft.options.save();
    }
    private void apply(){
        ResourcePacks packs=minecraft.getResourcePacks();
        List<ResourcePacks.Entry> before=new ArrayList<>(packs.getApplied()),order=new ArrayList<>();
        for(String name:selected){
            ResourcePacks.Entry found=null;
            for(ResourcePacks.Entry e:packs.getAvailable())if(name.equals(e.getName())){found=e;break;}
            if(found==null){say("This pack is gone. Remove it or put it back: "+name);return;}
            if(found.getFormat()!=1&&!minecraft.options.incompatibleResourcePacks.contains(name)){
                say("Made for another version. Allow it once in Minecraft's own list: "+name);return;
            }
            order.add(found);
        }
        Collections.reverse(order);
        try{install(order);say("Your packs are on.");}
        catch(RuntimeException failed){
            try{install(before);say("Those packs did not load. Your old ones are back.");}
            catch(RuntimeException second){say("The packs did not load. Look at Minecraft's own list.");}
        }
        live=livePacks();pictures.clear();warned=false;
    }
    /** Leaves, after one warning when the new order was not applied. */
    private void leave(Runnable go){
        if(!warned&&!selected.equals(live)){warned=true;say("Press Apply to use the new order, or leave again to drop it.");return;}
        go.run();
    }
    private void go(int tab,boolean gear,boolean hud){
        leave(()->{
            if(parent instanceof StudioScreen)((StudioScreen)parent).from(tab,gear,hud);
            else minecraft.openScreen(parent);
        });
    }
    @Override void back(){if(preview!=null)lookAway();else if(view>0)up();else leave(()->minecraft.openScreen(parent));}
    @Override void release(){drag=-1;super.release();}
    /** Puts the pack that is being dragged at another place. */
    private void carry(int to){
        to=Math.max(0,Math.min(selected.size()-1,to));
        if(drag<0||to==drag)return;
        selected.add(to,selected.remove(drag));drag=to;
        confirm=false;warned=false;
    }
    @Override boolean typed(char ch,int key){
        if(key==Keyboard.KEY_F5){refresh();forget();if(view==2)show(mine()?0:1,null);PackFolders.start(minecraft.getResourcePacks().getDirectory(),8);return true;}
        if(preview!=null)return key!=Keyboard.KEY_TAB&&!enter(key);
        if(focus!=null&&focus.startsWith("use:")&&ctrl()&&(key==Keyboard.KEY_UP||key==Keyboard.KEY_DOWN)){
            drag=selected.indexOf(focus.substring(4));
            carry(drag+(key==Keyboard.KEY_UP?-1:1));
            if(drag>=0){
                if(drag*STEP<used.target)used.glide(drag*STEP,System.nanoTime());
                else if((drag+1)*STEP>used.target+used.h)used.glide((drag+1)*STEP-used.h,System.nanoTime());
            }
            drag=-1;return true;
        }
        return false;
    }
    private void add(String name){
        if(selected.size()>=512){say("That is the most packs there can be.");return;}
        selected.add(0,name);available.remove(name);
        used.glide(0,System.nanoTime());confirm=false;warned=false;
    }
    private void drop(String name){
        selected.remove(name);
        if(known.containsKey(name)){available.add(name);available.sort(String.CASE_INSENSITIVE_ORDER);}
        confirm=false;warned=false;
    }

    @Override void before(){
        if(minecraft.world==null)gg.gore.menu.GoreTitle.backdrop(minecraft);
        arrived();
        if(preview!=null&&previewPicture==0&&preview.pixels!=null)previewPicture=Iron.picture(PackPreview.W,PackPreview.H,PackPreview.rgba(preview.pixels));
        // A few small pictures a frame, only of packs that can be seen. Gore's own are read by the game in their full size: two at most.
        int budget=2,small=8;
        if(view==2)for(int n=client.inside.size(),i=Math.max(n,(int)(all.pos/STEP));i-n<client.packs.size()&&i*STEP<all.pos+Math.max(all.h,600)&&small>0;i++){
            PackFolders.Pack pack=client.packs.get(i-n);
            if(theirs.containsKey(pack))continue;
            small--;
            theirs.put(pack,pack.picture==null?0:Iron.picture(64,64,pack.picture));
        }
        for(int side=view==0?0:1;side<2;side++){
            List<String> names=side==0?available:selected;
            Scroll s=side==0?all:used;
            int before=side==0?1+sorted.size():0;
            for(int i=Math.max(0,(int)(s.pos/STEP)-before);i<names.size()&&(i+before)*STEP<s.pos+Math.max(s.h,600)&&budget>0;i++){
                String name=names.get(i);
                ResourcePacks.Entry e=known.get(name);
                if(e==null||pictures.containsKey(name))continue;
                budget--;
                int id=0;
                try{e.bindIconTexture(minecraft.getTextureManager());id=GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);}
                catch(RuntimeException broken){/* a pack without a usable picture */}
                pictures.put(name,id);
            }
        }
    }
    private void tile(String key,String name,float x,float y,boolean on,boolean hot){
        ResourcePacks.Entry e=known.get(name);
        String help=e==null?"This pack is gone":e.getDescription()==null?"":e.getDescription().replaceAll("§.","").replace('\n',' ');
        tile(key,pictures.get(name),"grid",shown(name),help,x,y,on,hot);
    }
    private void tile(String key,Integer picture,String icon,String title,String help,float x,float y,boolean on,boolean hot){
        forge.plate(key,x,y,WIDE,TILE,18,false,3,0,on,hot);
        Iron.fill(x+18,y+18,64,64,Iron.PIT);
        if(picture!=null&&picture!=0)Iron.image(picture,x+20,y+20,60,60,0,0,1,1,true);
        else Iron.icon(icon,x+34,y+34,32,Iron.DEAD);
        words(title,help,x,y,on);
    }
    private void words(String title,String help,float x,float y,boolean on){
        float room=WIDE-104-120;
        title=Iron.fit(title,room,23,Iron.BOLD);
        float line=help.isEmpty()?50:38;
        if(on)Iron.text(title,x+104,y+line+2,23,Iron.BOLD,Iron.CLOT);
        Iron.text(title,x+104,y+line,23,Iron.BOLD,on?Iron.ON_WORD:Iron.INK);
        Iron.text(Iron.fit(help,room,18,Iron.THIN),x+104,y+66,18,Iron.THIN,on?Iron.ON_SOFT:Iron.SOFT);
    }
    @Override void paint(){
        cover(preview!=null);
        paintLists();
        if(preview!=null){Iron.flush();cover(false);paintPreview();}
    }
    private void paintLists(){
        dim(.38f);
        shell(null,0,0,0,0,true);
        StudioScreen studio=parent instanceof StudioScreen?(StudioScreen)parent:null;
        if(studio!=null)head(1,false,i->{if(i!=1)go(i,false,false);},studio.world()?()->go(0,false,true):null,()->go(0,true,false),()->leave(()->studio.closeFrom(this)));
        else{Iron.text("Packs",wx+146,wy+47,32,Iron.BOLD,Iron.INK);close(this::back);}

        float x=wx+28,x2=x+616,right=wx+ww-28,bar=wy+114;
        float at=x+4;
        Iron.text("Set",at,bar+24,22,Iron.BOLD,Iron.SOFT);
        at+=Iron.width("Set",22,Iron.BOLD)+12;
        at=chips("set",new String[]{"1","2","3","4"},slot-1,at,bar+4,40,22,15,i->{slot=i+1;confirm=false;profile(false);})+12;
        word("save",confirm?"Replace":"Save",at,bar+1,46,confirm,()->profile(true));
        right-=wide("Online packs");
        word("online","Online packs",right,bar+1,46,false,this::online);
        right-=wide("Open pack folder")+8;
        word("folder","Open pack folder",right,bar+1,46,false,this::folder);

        float top=wy+216,h=wy+wh-26-66-top;
        Iron.text(view==0?"Your packs":view==1?"Other clients":client.parent==null&&!client.name.isEmpty()?client.name:Iron.fit(shown(client.name),WIDE-160,24,Iron.BOLD),x+4,wy+190,24,Iron.BOLD,Iron.INK);
        if(view>0)word("view","Back",x+WIDE-wide("Back"),wy+169,42,false,this::up);
        Iron.text("In use, the top one wins",x2+4,wy+190,24,Iron.BOLD,Iron.INK);
        List<PackFolders.Client> others=PackFolders.clients();
        boolean waiting=PackFolders.waiting();
        int first=1+sorted.size();
        float y=open(all,x,top,WIDE,h,(view==0?first+available.size():view==2?client.inside.size()+client.packs.size():others.size())*STEP);
        if(view==1)for(int i=0;i<others.size();i++)open(others.get(i),x,y+2+i*STEP);
        int folders=view==2?client.inside.size():0;
        for(int i=0;i<folders;i++)open(client.inside.get(i),x,y+2+i*STEP);
        if(view==2)for(int i=0;i<client.packs.size();i++){
            PackFolders.Pack pack=client.packs.get(i);
            String key="take:"+pack.name;
            float ty=y+2+(folders+i)*STEP;
            boolean hot=over(x,ty,WIDE,TILE),have=known.containsKey(pack.name);
            if(seen(ty,TILE)){
                tile(key,theirs.get(pack),"grid",shown(pack.name),coming.contains(pack.name)?"Copying...":selected.contains(pack.name)?"In use":have?"In your packs already":pack.help,x,ty,false,hot);
                if(!selected.contains(pack.name)&&!coming.contains(pack.name))Iron.icon("plus",x+WIDE-56,ty+36,28,hot?Iron.LIT:Iron.MUTED);
            }
            hit(key,x,ty,WIDE,TILE,()->take(pack)).shape(18,false);
            eye(key,x,ty,()->look(pack.file,pack.name,selected.contains(pack.name)?null:()->take(pack)));
        }
        if(view==0){
            row("others","grid","Other clients",waiting?"Looking for them...":others.isEmpty()?"None were found on this PC":names(others),x,y+2,()->show(1,null));
            for(int i=0;i<sorted.size();i++)open(sorted.get(i),x,y+2+(i+1)*STEP);
        }
        if(view==0)for(int i=0;i<available.size();i++){
            String name=available.get(i),key="add:"+name;
            float ty=y+2+(first+i)*STEP;
            boolean hot=over(x,ty,WIDE,TILE);
            if(seen(ty,TILE)){
                tile(key,name,x,ty,false,hot);
                Iron.icon("plus",x+WIDE-56,ty+36,28,hot?Iron.LIT:Iron.MUTED);
            }
            hit(key,x,ty,WIDE,TILE,()->add(name)).shape(18,false);
            eye(key,x,ty,()->look(new java.io.File(minecraft.getResourcePacks().getDirectory(),name),name,()->add(name)));
        }
        shut(x+WIDE+10);
        String nothing=view==1?others.isEmpty()&&waiting?"Looking for other clients...":others.isEmpty()?"No other client was found on this PC.":""
            :view==2&&client.packs.isEmpty()&&client.inside.isEmpty()?"No packs for this version of Minecraft in here.":"";
        if(!nothing.isEmpty())Iron.lines(nothing,x+4,top+24,WIDE-40,20,26,Iron.THIN,Iron.SOFT,3);
        if(view==0&&available.isEmpty())Iron.lines(selected.isEmpty()?"No packs yet. Put them in the pack folder, or get one online.":"All your packs are in use.",x+4,top+24+first*STEP,WIDE-40,20,26,Iron.THIN,Iron.SOFT,3);

        y=open(used,x2,top,WIDE,h,(selected.size()+1)*STEP);
        for(int pass=0;pass<2;pass++)for(int i=0;i<selected.size();i++){
            boolean carried=drag==i&&dragging();
            if(carried!=(pass==1))continue; // the dragged one lies on top
            String name=selected.get(i),key="use:"+name;
            float ty=carried?forge.my-grabbed:y+2+i*STEP;
            if(seen(ty,TILE)){
                if(carried)Iron.flush();
                boolean hot=carried||over(x2,ty,WIDE,TILE);
                tile(key,name,x2,ty,true,hot);
                if(!carried)forge.ghost("off:"+name,"close",x2+WIDE-64,ty+28,44,24,Iron.ON_CLOSE,over(x2+WIDE-64,ty+28,44,44),false);
            }
            int one=i;
            float from=ty;
            hit(key,x2,ty,WIDE,TILE,null).shape(18,false).alt(()->drop(name)).drag(new Drag(){
                float startY=Float.NaN;
                @Override public void to(float mx,float my){
                    if(Float.isNaN(startY)){startY=my;grabbed=my-from;}
                    if(drag<0){if(Math.abs(my-startY)<6)return;drag=one;}
                    if(my<used.y+30)used.glide(used.target-STEP,System.nanoTime());
                    else if(my>used.y+used.h-30)used.glide(used.target+STEP,System.nanoTime());
                    carry((int)Math.floor((my-used.y+used.pos)/STEP));
                }
                @Override public void end(){drag=-1;}
            });
            hit("off:"+name,x2+WIDE-64,ty+28,44,44,()->drop(name)).quiet();
            if(!carried&&known.containsKey(name))eye(key,x2,ty,()->look(new java.io.File(minecraft.getResourcePacks().getDirectory(),name),name,null));
        }
        float ty=y+2+selected.size()*STEP;
        if(seen(ty,TILE)){
            forge.plate("default",x2,ty,WIDE,TILE,18,false,3,0,false,false);
            Iron.icon("grid",x2+34,ty+34,32,Iron.IDLE);
            words("Default","The look of Minecraft itself",x2,ty,false);
        }
        shut(x2+WIDE+10);

        boolean changed=!selected.equals(live);
        float by=wy+wh-26-52,bx=wx+ww-28;
        bx-=wide("Apply")+30;
        button("apply","Apply",bx,by,wide("Apply")+30,52,21,changed,this::apply);
        if(changed){
            bx-=wide("Undo")+10;
            word("undo","Undo",bx,by,52,false,()->{selected.clear();selected.addAll(live);updateList();});
        }
        word("vanilla","Minecraft's own list",x,by,52,false,()->leave(()->{opened=false;minecraft.openScreen(new ResourcePacksScreen(this));}));
    }
}
