package dev.goreclient.port1710.gui;

import dev.goreclient.port1710.clips.ClipFile;
import dev.goreclient.port1710.clips.Clips;
import dev.goreclient.port1710.clips.Library;
import dev.goreclient.port1710.clips.Moment;
import dev.goreclient.port1710.clips.Project;
import dev.goreclient.port1710.clips.Replay;
import gg.gore.menu.Iron;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import org.lwjgl.opengl.GL11;

/** Everything in the clips folder: clips, long recordings, projects, your own folders and the bin. */
public final class ClipListScreen extends IronScreen implements Replay.Ours {
    private static final float CARD=380,GAP=16,PIC=214,TALL=PIC+74;
    private static final String[] PAGES={"All","Clips","Recordings","Projects","Favorites","Bin"};
    private static final int FAVORITES=4,BIN=5;
    private static int page;
    /** One of your own folders, or null. */
    private static String inside;
    private final Screen parent;
    private final Scroll list=new Scroll(),places=new Scroll();
    private volatile List<Library.Item> all;
    private volatile List<String> folders=new ArrayList<>();
    private volatile String problem;
    private final Map<Path,Integer> pictures=new HashMap<>();
    private final Set<Path> picked=new HashSet<>();
    private Path removing,naming;
    private final StudioTextInput name=new StudioTextInput(60,"Name"),search=new StudioTextInput(40,"Search"),fresh=new StudioTextInput(30,"New folder");
    private Runnable leaving;
    private Library.Item moving;
    private boolean opening;

    public ClipListScreen(Screen parent){this.parent=parent;ww=1256;search.enter=()->type(null);reload();}
    @Override float wh(){return 900;}

    private static Path root(){return Moment.folder(Minecraft.getInstance());}
    private void reload(){
        Path root=root();
        Thread t=new Thread(()->{
            List<Library.Item> found=new ArrayList<>();
            try{found=Library.all(root);}catch(IOException|RuntimeException failure){problem="The clips folder cannot be read.";failure.printStackTrace();}
            folders=Library.folders(root);
            all=found;
        },"Gore clip list");
        t.setDaemon(true);t.start();
    }
    @Override void before(){
        List<Library.Item> now=all;
        if(now==null)return;
        int made=0;
        for(Library.Item item:now){
            if(pictures.containsKey(item.path))continue;
            pictures.put(item.path,load(item.picture));
            if(++made==4)break;
        }
        if(problem!=null){say(problem);problem=null;}
    }
    private static int load(byte[] jpg){
        if(jpg.length==0)return 0;
        try{
            BufferedImage image=ImageIO.read(new ByteArrayInputStream(jpg));
            if(image==null)return 0;
            int w=image.getWidth(),h=image.getHeight();
            int[] row=image.getRGB(0,0,w,h,null,0,w);
            byte[] rgba=new byte[w*h*4];
            for(int i=0;i<row.length;i++){rgba[i*4]=(byte)(row[i]>>16);rgba[i*4+1]=(byte)(row[i]>>8);rgba[i*4+2]=(byte)row[i];rgba[i*4+3]=-1;}
            return Iron.picture(w,h,rgba);
        }catch(IOException|RuntimeException broken){return 0;}
    }
    @Override public void removed(){
        super.removed();
        for(int id:pictures.values())if(id!=0)GL11.glDeleteTextures(id);
        pictures.clear();
    }
    @Override void back(){
        if(naming!=null){naming=null;type(null);return;}
        if(typing()!=null){type(null);return;}
        if(moving!=null){moving=null;return;}
        if(leaving!=null){leaving=null;return;}
        if(!picked.isEmpty()){picked.clear();return;}
        minecraft.openScreen(parent);
    }

    // ---- opening

    /** A replay needs the game for itself, so a server is left first. */
    private void go(Runnable run){
        if(opening)return;
        if(minecraft.world!=null&&leaving==null){leaving=run;return;}
        leaving=null;opening=true;
        run.run();
    }
    private void failed(String text){opening=false;say(text);reload();}
    private void watch(Library.Item item){
        if(item.binned){say("Put it back first.");return;}
        if(item.damaged){if(item.kind==Library.PROJECT)say("This project is damaged.");else repair(item);return;}
        if(item.modern!=Moment.sameVersion()){say("This clip is from Minecraft "+(item.modern?"1.8.9":"1.7.10")+". Open it there.");return;}
        if(item.kind==Library.PROJECT)go(()->ClipScreen.open(minecraft,item.path,this::failed));
        else go(()->ClipScreen.open(minecraft,Collections.singletonList(item.clip),this::failed));
    }
    /** The chosen ones in one project, oldest first. */
    private void together(){
        List<ClipFile> clips=new ArrayList<>();
        for(Library.Item item:all)if(picked.contains(item.path)&&item.clip!=null)clips.add(0,item.clip);
        if(!clips.isEmpty())go(()->ClipScreen.open(minecraft,clips,this::failed));
    }
    private void pick(Library.Item item){
        if(item.kind==Library.PROJECT||item.binned||item.damaged||item.modern!=Moment.sameVersion()){say("Only clips from this version can be put together.");return;}
        if(!picked.remove(item.path))picked.add(item.path);
    }
    private void repair(Library.Item item){
        say("Saving what is left of it.");
        Path root=root();
        Thread t=new Thread(()->{
            String said;
            try{ClipFile whole=Library.repair(root,item);said="Saved "+Clips.length(whole.ticks)+" of it.";}
            catch(IOException failure){said=failure.getMessage()==null?"It cannot be saved.":failure.getMessage();}
            catch(RuntimeException|OutOfMemoryError failure){said="It cannot be saved.";}
            String text=said;
            minecraft.executeTask(()->{say(text);reload();});
        },"Gore clip repair");
        t.setDaemon(true);t.start();
    }

    // ---- changing

    private interface Change{void run()throws IOException;}
    private void change(Change what,String wrong){
        try{what.run();}catch(IOException failure){say(wrong);}
        reload();
    }
    private void remove(Library.Item item){
        boolean sure=item.path.equals(removing);
        if(item.binned){
            if(!sure){removing=item.path;say("Click again to delete it for good.");return;}
            removing=null;
            change(()->{Library.delete(root(),item);say("Deleted.");},"It could not be deleted.");
            return;
        }
        if(item.used>0&&!sure){removing=item.path;say("It is used in "+item.used+(item.used==1?" project":" projects")+". Click again to put it in the bin.");return;}
        removing=null;picked.remove(item.path);
        change(()->{Library.bin(root(),item);say("In the bin for 30 days.");},"It could not be moved to the bin.");
    }
    private void rename(Library.Item item){
        naming=item.path;removing=null;
        String now=item.kind==Library.PROJECT?item.title:item.clip==null||item.clip.name()==null?"":item.clip.name();
        name.setText(now);name.setPlaceholder(item.place);
        name.enter=()->named(item);
        type(name);
    }
    private void named(Library.Item item){
        String to=ClipFile.clean(name.getText());
        naming=null;type(null);
        if(to.equals(item.title))return;
        if(to.isEmpty()&&item.kind==Library.PROJECT)return;
        change(()->{
            Path next=Library.rename(root(),item,to);
            Integer picture=pictures.remove(item.path);
            if(picture!=null)pictures.put(next,picture);
        },"It could not be renamed.");
    }
    private void copy(Library.Item item){
        change(()->{Files.copy(item.path,ClipFile.free(item.path.getParent(),item.title+" copy",Project.END));say("Copied.");},"It could not be copied.");
    }
    private void file(Library.Item item,String to){
        moving=null;type(null);
        change(()->{Library.file(root(),item,to);say(to.isEmpty()?"Out of the folder.":"Moved to "+to+".");},"It could not be moved.");
    }
    private void folder(Path path){
        try{Files.createDirectories(path);Library.show(path,()->say("Your clips are in "+path));}
        catch(IOException|RuntimeException failure){say("Your clips are in "+path);}
    }
    private boolean shows(Library.Item item){
        if(item.binned!=(inside==null&&page==BIN))return false;
        if(inside!=null?!inside.equals(item.folder):page==FAVORITES?!item.favorite:page>0&&page<FAVORITES&&item.kind!=page-1)return false;
        String words=search.getText().trim().toLowerCase(java.util.Locale.ROOT);
        return words.isEmpty()||(item.title+" "+item.place+" "+item.folder).toLowerCase(java.util.Locale.ROOT).contains(words);
    }

    // ---- drawing

    @Override void paint(){
        dim(.45f);
        boolean under=moving!=null;
        cover(under);
        shell("Clips",0,0,0,0,false);
        close(this::back);
        List<Library.Item> shown=new ArrayList<>();
        if(all!=null)for(Library.Item item:all)if(shows(item))shown.add(item);
        float x=wx+28,w=3*CARD+2*GAP,row=wy+100;
        float at=chips("page",PAGES,inside==null?page:-1,x,row,42,19,13,i->{page=i;inside=null;list.set(0);removing=null;})+14;
        List<String> own=folders;
        if(inside!=null&&!own.contains(inside))inside=null;
        for(String one:own){
            float wide=wide(one);
            if(at+wide>x+w-250){Iron.text("...",at,row+21,20,Iron.BOLD,Iron.SOFT);break;}
            at+=word("in"+one,one,at,row,42,one.equals(inside),()->{inside=one.equals(inside)?null:one;list.set(0);})+8;
        }
        field("search",search,x+w-230,row,230,42,null);
        float top=row+60,h=wy+wh-96-top;
        int count=shown.size();
        float from=open(list,x,top,w,h,(count+2)/3*(TALL+GAP));
        for(int i=0;i<count;i++)card(shown.get(i),i,x+i%3*(CARD+GAP),from+i/3*(TALL+GAP));
        shut(wx+ww-24);
        if(all==null)Iron.center("Loading",x,w,top+h/2,26,Iron.BOLD,Iron.MUTED);
        else if(count==0){
            boolean none=page==0&&inside==null&&search.getText().trim().isEmpty();
            Iron.center(none?"No clips yet":"Nothing here",x,w,top+h/2-22,30,Iron.BOLD,Iron.INK);
            if(none)Iron.center("Turn on Clips in Mods, play, and press "+dev.goreclient.port1710.studio.StudioInput.Action.CLIP.keyName()+" after something good happens.",x,w,top+h/2+18,20,Iron.THIN,Iron.SOFT);
        }
        foot(x,w,shown);
        if(!under)return;
        cover(false);
        dim(.5f);
        hit("veil",0,0,W,H,()->moving=null).quiet();
        places();
    }
    private void card(Library.Item item,int i,float cx,float cy){
        if(!seen(cy,TALL))return;
        boolean hot=over(cx,cy,CARD,TALL)||at("clip"+i),chosen=picked.contains(item.path);
        forge.plate("clip"+i,cx,cy,CARD,TALL,18,true,3,0,chosen,hot);
        int id=pictures.getOrDefault(item.path,0);
        if(id!=0)Iron.image(id,cx+8,cy+8,CARD-16,PIC-8,0,.01f,1,.99f,false);
        else if(item.damaged)Iron.center(item.kind==Library.PROJECT?"Damaged":"Click to save what is left",cx+8,CARD-16,cy+PIC/2,20,Iron.BOLD,Iron.WARN);
        if(!item.damaged){
            String time=Clips.length(item.ticks);
            float tw=Iron.width(time,19,Iron.BOLD)+20;
            Iron.fill(cx+CARD-16-tw,cy+PIC-36,tw,28,0xc0000000);
            Iron.center(time,cx+CARD-16-tw,tw,cy+PIC-22,19,Iron.BOLD,Iron.LIT);
            String kind=item.kind==Library.PROJECT?"Project":item.kind==Library.RECORDING?"Recording":"";
            if(!kind.isEmpty()){
                float kw=Iron.width(kind,17,Iron.BOLD)+20;
                Iron.fill(cx+16,cy+PIC-36,kw,28,0xc0000000);
                Iron.center(kind,cx+16,kw,cy+PIC-22,17,Iron.BOLD,Iron.LIT);
            }
        }
        boolean mine=item.path.equals(naming);
        hit("clip"+i,cx,cy,CARD,TALL,()->{if(!picked.isEmpty()||ctrl())pick(item);else watch(item);}).shape(18,true).alt(()->pick(item));
        int ink=chosen?Iron.ON:Iron.MUTED;
        float keys=cx+CARD-60;
        if(!mine){
            ghost("bin"+i,"trash",item.binned?"Delete for good":"Delete",keys,cy+PIC+10,48,26,item.path.equals(removing)?Iron.WARN:ink,false,()->remove(item));keys-=46;
            if(item.binned){ghost("back"+i,"undo","Put back",keys,cy+PIC+10,48,26,ink,false,()->change(()->{Library.restore(root(),item);say("Put back.");},"It could not be put back."));keys-=46;}
            else if(!item.damaged){
                ghost("name"+i,"pencil","Rename",keys,cy+PIC+10,48,26,ink,false,()->rename(item));
                keys-=46;
            }
            float words=keys+36-cx;
            String when=new SimpleDateFormat("d MMM yyyy, HH:mm").format(new Date(item.made));
            boolean called=!item.title.equals(item.place);
            Iron.text(Iron.fit(item.title,words,22,Iron.BOLD),cx+18,cy+PIC+24,22,Iron.BOLD,chosen?Iron.ON:hot?Iron.LIT:Iron.INK);
            Iron.text(Iron.fit(called&&!item.place.isEmpty()?when+", "+item.place:when,words,18,Iron.THIN),cx+18,cy+PIC+50,18,Iron.THIN,chosen?Iron.ON_SOFT:Iron.SOFT);
        }else{
            field("name",name,cx+12,cy+PIC+13,CARD-84,46,null);
            ghost("named"+i,"check","Save name",cx+CARD-60,cy+PIC+10,48,26,Iron.ON,false,()->named(item));
        }
        if(item.binned||item.damaged)return;
        // On the picture while the mouse is there, a favorite shows its star always.
        if(hot||item.favorite)shadow(cx+CARD-58,cy+14);
        if(hot||item.favorite)ghost("star"+i,"star",item.favorite?"No favorite":"Favorite",cx+CARD-58,cy+14,42,24,item.favorite?0xffffd23f:Iron.LIT,false,()->{Library.favorite(root(),item,!item.favorite);});
        if(!hot)return;
        shadow(cx+CARD-104,cy+14);
        ghost("move"+i,"folder","Move to a folder",cx+CARD-104,cy+14,42,24,Iron.LIT,false,()->{moving=item;fresh.setText("");});
        if(item.kind==Library.PROJECT){shadow(cx+CARD-150,cy+14);ghost("copy"+i,"copy","Copy",cx+CARD-150,cy+14,42,24,Iron.LIT,false,()->copy(item));}
        else{shadow(cx+CARD-150,cy+14);ghost("pick"+i,"check",chosen?"Not this one":"Choose, to edit several together",cx+CARD-150,cy+14,42,24,Iron.LIT,false,()->pick(item));}
    }
    private static void shadow(float x,float y){Iron.fill(x,y,42,42,0x90000000);}

    private void foot(float x,float w,List<Library.Item> shown){
        float by=wy+wh-76,at=x,right=x+w;
        if(opening){Iron.right("Opening",right,by+25,21,Iron.BOLD,Iron.SOFT);return;}
        if(leaving!=null){
            right-=wide("Leave and watch");
            word("sure","Leave and watch",right,by,50,true,()->go(leaving));
            Iron.right("You leave this "+(minecraft.isIntegratedServerRunning()?"world":"server")+" first.",right-16,by+25,20,Iron.THIN,Iron.INK);
        }else if(!picked.isEmpty()){
            String text="Edit "+picked.size()+(picked.size()==1?" clip":" together");
            right-=wide(text);
            word("together",text,right,by,50,true,this::together);
            right-=wide("None")+10;
            word("none","None",right,by,50,false,picked::clear);
        }else{
            String last=Library.last(root());
            Path path=last.isEmpty()?null:root().resolve(last);
            if(all!=null&&page==0&&inside==null)for(Library.Item item:all)if(item.path.equals(path)&&!item.binned&&item.modern==Moment.sameVersion()){
                String text="Go on with "+Iron.fit(item.title,220,20,Iron.BOLD);
                right-=wide(text);
                word("last",text,right,by,50,true,()->watch(item));
            }
            if(all!=null&&right-at>620){
                String text=shown.size()+(shown.size()==1?" item, ":" items, ")+size(Library.size(shown));
                Iron.right(text,right-18,by+25,18,Iron.THIN,Iron.SOFT);
            }
        }
        at+=word("folder","Clips folder",at,by,50,false,()->folder(root()))+12;
        word("videos","Videos folder",at,by,50,false,()->{
            Path path=ClipScreen.videos(minecraft);
            if(!Library.videos(root()).isEmpty()&&!Files.isDirectory(path))say(path+" is not there anymore. Choose another folder when you make a video.");
            else folder(path);
        });
    }
    private static String size(long bytes){return bytes>=1e9?String.format(java.util.Locale.ROOT,"%.1f GB",bytes/1e9):Math.max(bytes>0?1:0,Math.round(bytes/1e6))+" MB";}

    private void places(){
        float w=520,h=560,x=(W-w)/2,y=(H-h)/2;
        Iron.window(x,y,w,h,22,0,0,0,0,0);
        hit("sheet",x,y,w,h,()->{}).quiet();
        Iron.text("Move to a folder",x+30,y+42,26,Iron.BOLD,Iron.INK);
        ghost("shut","close","Close",x+w-66,y+18,48,24,Iron.MUTED,false,()->moving=null);
        Library.Item item=moving;
        List<String> names=new ArrayList<>(folders);
        if(!item.folder.isEmpty())names.add(0,"");
        float top=open(places,x+30,y+84,w-84,h-180,names.size()*54);
        for(int i=0;i<names.size();i++){
            String one=names.get(i);
            float ry=top+i*54;
            boolean hot=over(x+30,ry,w-84,48);
            if(seen(ry,48)){forge.shade("place"+i,x+30,ry,w-84,48,12,hot,.7f);Iron.text(one.isEmpty()?"No folder":one,x+46,ry+24,20,Iron.BOLD,one.equals(item.folder)?Iron.DIM:hot?Iron.LIT:Iron.INK);}
            hit("place"+i,x+30,ry,w-84,48,()->file(item,one));
        }
        shut(x+w-36);
        fresh.enter=()->{String to=ClipFile.clean(fresh.getText());if(!to.isEmpty())file(item,to);};
        field("fresh",fresh,x+30,y+h-76,w-190,48,null);
        button("make","Create",x+w-148,y+h-76,118,48,20,true,fresh.enter);
    }
}
