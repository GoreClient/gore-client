package dev.goreclient.port1710.gui;

import dev.goreclient.port1710.clips.ClipFile;
import dev.goreclient.port1710.clips.Clips;
import dev.goreclient.port1710.clips.Export;
import dev.goreclient.port1710.clips.Film;
import dev.goreclient.port1710.clips.Library;
import dev.goreclient.port1710.clips.Moment;
import dev.goreclient.port1710.clips.Project;
import dev.goreclient.port1710.clips.Replay;
import dev.goreclient.port1710.clips.Source;
import dev.goreclient.port1710.hud.HudProfiles;
import dev.goreclient.port1710.studio.WorldColor;
import gg.gore.menu.Iron;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import net.minecraft.client.Minecraft;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/** The editor: clips one after the other, cut, slowed down, seen from anywhere, with titles, and the video of all that. */
public final class ClipScreen extends IronScreen implements Replay.Ours {
    private static final String[] PAGES={"Clip","Camera","Look","HUD","Sound","Titles"},VIEWS={"As played","Behind","Front","Free"},
        SPEEDS={"1/8","1/4","1/2","1x","2x","4x"},EASES={"Steady","Start soft","End soft","Both","Jump"},PATHS={"Smooth","Straight","Heavy"},
        CROSSES={"Cut","0.5 s","1 s","2 s"},BACKS={"None","Box","Round"},FONTS={"Gore","Minecraft","Plain"};
    private static final double[] SPEED={.125,.25,.5,1,2,4},CROSS={0,.5,1,2};
    private static final int[] COLORS={0xffffffff,0xff101014,0xffe32636,0xffff8a1f,0xffffd23f,0xff3ecf6b,0xff38b6ff,0xffb06bff,0xffff7ac0};
    private static final float SIDE=520,LOW=306,HEAD=70;

    private final Film film;
    /** Null until the project has a file. */
    private Path file;
    private String title,saved;
    private int part,key=-1,caption=-1,page;
    private boolean bare,leaving,adding;
    private double seek=-1;
    private final VideoPanel video=new VideoPanel(this);
    private final Scroll side=new Scroll(),picks=new Scroll();

    private ClipScreen(Film film,Path file,String title){
        this.film=film;this.file=file;this.title=title;
        // One that was only cut apart at its pauses is nothing to ask about when you leave.
        saved=film.project().text();
        nameBox.setText(title);
        nameBox.changed=()->{this.title=nameBox.getText();};
        nameBox.enter=()->type(null);
        captionBox.changed=()->{Project.Title t=caption();if(t!=null)edit("words",()->t.text=captionBox.getText());};
        captionBox.enter=()->type(null);
        valueBox.enter=this::entered;
        Export.look(Library.ffmpeg(root()));
    }

    // ---- opening

    private static Path root(){return Moment.folder(Minecraft.getInstance());}
    public static Path videos(Minecraft game){
        String chosen=Library.videos(Moment.folder(game));
        if(!chosen.isEmpty())try{return Paths.get(chosen);}catch(java.nio.file.InvalidPathException odd){/* the usual one then */}
        Path own=Paths.get(System.getProperty("user.home"),"Videos");
        return Files.isDirectory(own)?own.resolve("Gore Client"):game.gameDir.toPath().resolve("clips").resolve("videos");
    }
    /** One clip, without what was left out while it was paused. */
    public static Project of(Path root,ClipFile clip,Source source){
        Project project=new Project();
        project.parts.addAll(source.parts(Film.name(root,clip.path)));
        return project;
    }
    /** Reads the clips beside the game, then shows them. */
    public static void open(Minecraft game,List<ClipFile> clips,Consumer<String> failed){
        load(game,failed,()->{
            Project all=new Project();
            Map<String,Source> sources=new HashMap<>();
            for(ClipFile clip:clips){Source s=Source.read(clip);sources.put(Film.name(root(),clip.path),s);all.parts.addAll(of(root(),clip,s).parts);}
            ClipFile first=clips.get(0);
            return new Loaded(all,sources,null,clips.size()>1?"New project":first.name()==null?first.place:first.name(),"");
        });
    }
    public static void open(Minecraft game,Path project,Consumer<String> failed){
        load(game,failed,()->{
            Project p=Project.read(project);
            List<String> gone=new ArrayList<>();
            Map<String,Source> sources=Film.read(p,root(),gone);
            if(p.parts.isEmpty())throw new IOException("The clips of this project are gone.");
            return new Loaded(p,sources,project,project.getFileName().toString().replace(Project.END,""),gone.isEmpty()?"":"Missing and left out: "+String.join(", ",gone));
        });
    }
    private interface Loader{Loaded run()throws IOException;}
    private static final class Loaded{
        final Project project;final Map<String,Source> sources;final Path file;final String title,note;
        Loaded(Project project,Map<String,Source> sources,Path file,String title,String note){this.project=project;this.sources=sources;this.file=file;this.title=title;this.note=note;}
    }
    private static void load(Minecraft game,Consumer<String> failed,Loader what){
        Thread t=new Thread(()->{
            try{
                Loaded l=what.run();
                Replay.later(()->{
                    try{
                        Film film=Film.open(game,l.project,l.sources);
                        ClipScreen screen=new ClipScreen(film,l.file,l.title);
                        game.openScreen(screen);
                        if(l.file!=null)Library.last(root(),Film.name(root(),l.file));
                        if(l.note.isEmpty())film.play(true);else screen.say(l.note);
                    }catch(RuntimeException|Error failure){
                        failure.printStackTrace();
                        ClipListScreen list=new ClipListScreen(null);
                        game.openScreen(list);
                        list.say("This clip cannot be played.");
                    }
                });
            }catch(IOException|RuntimeException|OutOfMemoryError failure){
                String why=failure instanceof OutOfMemoryError?"There is not enough memory for this.":failure.getMessage()==null?"This clip is damaged.":failure.getMessage();
                if(!(failure instanceof IOException))failure.printStackTrace();
                game.executeTask(()->failed.accept(why));
            }
        },"Gore clip");
        t.setDaemon(true);t.start();
    }

    // ---- the project, and going back a step

    Film film(){return film;}
    String title(){return title;}
    private Project project(){return film.project();}
    private Project.Part part(){return project().parts.get(part);}
    private Project.Title caption(){return caption>=0&&caption<project().titles.size()?project().titles.get(caption):null;}
    private Project.Key key(){return key>=0&&key<part().keys.size()?part().keys.get(key):null;}
    private final List<String> undo=new ArrayList<>(),redo=new ArrayList<>();
    private String doing;
    private long doingAt;
    /** Does something that can be taken back. what: the same word again and again, as while dragging, counts as one step. */
    private void edit(String what,Runnable run){
        long time=System.nanoTime();
        if(what==null||!what.equals(doing)||time-doingAt>1_500_000_000L){
            undo.add(project().text());
            if(undo.size()>200)undo.remove(0);
        }
        doing=what;doingAt=time;
        redo.clear();
        run.run();
        fix();
    }
    private void fix(){
        part=Math.max(0,Math.min(part,project().parts.size()-1));
        if(key>=part().keys.size())key=-1;
        if(caption>=project().titles.size())caption=-1;
        // The picture follows the change.
        if(!film.playing())seek=Math.min(here(),project().length()-.001);
    }
    private void step(List<String> from,List<String> to){
        if(from.isEmpty())return;
        to.add(project().text());
        try{film.project(Project.of(from.remove(from.size()-1)));}catch(IOException never){return;}
        doing=null;type(null);
        caption=Math.min(caption,project().titles.size()-1);
        captionShown=null;
        fix();
    }
    private boolean changed(){return !project().text().equals(saved);}
    private boolean save(){
        String name=ClipFile.clean(title);
        if(name.isEmpty())name="Project";
        try{
            Path folder=Library.projects(root()),to=file;
            if(to==null||!to.getFileName().toString().equals(name+Project.END)){
                to=ClipFile.free(folder,name,Project.END);
                project().write(to);
                // Another name for the same project, not a second one.
                if(file!=null)Files.deleteIfExists(file);
            }else project().write(to);
            file=to;saved=project().text();title=name;
            if(typing()!=nameBox)nameBox.setText(name);
            Library.last(root(),Film.name(root(),file));
            say("Saved as "+name+".");
            return true;
        }catch(IOException failure){say("The project cannot be saved.");return false;}
    }
    private void leave(){
        Minecraft game=minecraft;
        film.close();
        game.openScreen(new ClipListScreen(null));
    }

    // ---- menu things

    @Override void place(){wx=0;wy=0;ww=W;wh=H;}
    @Override String notice(){return video.open||film.export!=null?"":super.notice();}
    @Override void back(){
        if(film.export!=null){film.export.cancel();return;}
        if(typing()!=null){type(null);return;}
        if(video.open){video.open=false;return;}
        if(adding){adding=false;return;}
        if(leaving){leaving=false;return;}
        if(bare){bare=false;return;}
        film.play(false);
        if(changed()){leaving=true;return;}
        leave();
    }
    private boolean covered(){return video.open||adding||leaving||film.export!=null;}
    @Override void release(){super.release();doing=null;turning=false;if(ghost>=0){drop();}}

    // ---- time

    /** Where the film is, or will be in a moment. */
    private double here(){return seek>=0?seek:film.clock();}
    private void seek(double to){film.play(false);seek=Math.max(0,Math.min(project().length()-.001,to));}
    private void play(){
        if(seek>=0){film.to(seek);seek=-1;}
        if(!film.playing()&&film.clock()>=project().length()-1)film.to(0);
        film.play(!film.playing());
    }
    /** The moment of the clip that is shown, for the chosen piece. */
    private double source(){return project().source(part,here());}

    @Override public void moves(double seconds){
        if(film.export!=null)return;
        if(seek>=0&&film.toward(seek,40_000_000L))seek=-1;
        if(film.playing())part=film.part();
        if(covered()||typing()!=null||!org.lwjgl.opengl.Display.isActive()||shown().view!=Replay.FREE)return;
        double f=down(Keyboard.KEY_W)-down(Keyboard.KEY_S),s=down(Keyboard.KEY_A)-down(Keyboard.KEY_D),v=down(Keyboard.KEY_SPACE)-down(Keyboard.KEY_LSHIFT),r=down(Keyboard.KEY_E)-down(Keyboard.KEY_Q);
        if(ctrl()&&(down(Keyboard.KEY_S)!=0||down(Keyboard.KEY_D)!=0)||f==0&&s==0&&v==0&&r==0)return;
        fly();
        double[] eye=film.replay().eye();
        double go=pace*(ctrl()?3:1)*seconds,yaw=Math.toRadians(eye[3]),pitch=Math.toRadians(eye[4]);
        film.replay().fly((-Math.sin(yaw)*Math.cos(pitch)*f+Math.cos(yaw)*s)*go,(-Math.sin(pitch)*f+v)*go,(Math.cos(yaw)*Math.cos(pitch)*f+Math.sin(yaw)*s)*go,walls);
        eye[5]=Math.max(-180,Math.min(180,eye[5]+r*45*seconds));
    }
    private static double pace=8;
    private static boolean walls;
    private static int down(int code){return Keyboard.isKeyDown(code)?1:0;}
    /** The piece in the picture, which is not always the chosen one. */
    private Project.Part shown(){return project().parts.get(Math.min(film.part(),project().parts.size()-1));}
    private void fly(){film.play(false);film.replay().startFlying();}
    private float turnX,turnY;
    private boolean turning;
    private void look(float x,float y){
        if(turning&&shown().view==Replay.FREE&&(x!=turnX||y!=turnY)){
            fly();
            double[] eye=film.replay().eye();
            eye[3]+=(x-turnX)*.18;
            eye[4]=Math.max(-90,Math.min(90,eye[4]+(y-turnY)*.18));
        }
        turning=true;turnX=x;turnY=y;
    }
    private void view(int to){
        edit(null,()->{part().view=to;if(to==Replay.FREE&&part().eye==null&&film.part()==part)film.replay().eye();});
        film.replay().flying=false;
    }

    // ---- keys

    @Override boolean typed(char ch,int code){
        if(film.export!=null)return true;
        if(covered())return false;
        if(ctrl())switch(code){
            case Keyboard.KEY_Z:step(shift()?redo:undo,shift()?undo:redo);return true;
            case Keyboard.KEY_Y:step(redo,undo);return true;
            case Keyboard.KEY_S:save();return true;
            case Keyboard.KEY_D:copy();return true;
            default:return true;
        }
        boolean free=shown().view==Replay.FREE;
        switch(code){
            case Keyboard.KEY_SPACE:if(!free)play();return true;
            case Keyboard.KEY_P:case Keyboard.KEY_RETURN:play();return true;
            case Keyboard.KEY_LEFT:seek(here()-(shift()?1:20));return true;
            case Keyboard.KEY_RIGHT:seek(here()+(shift()?1:20));return true;
            case Keyboard.KEY_HOME:seek(0);return true;
            case Keyboard.KEY_END:seek(project().length());return true;
            case Keyboard.KEY_I:trim(true);return true;
            case Keyboard.KEY_O:trim(false);return true;
            case Keyboard.KEY_X:split();return true;
            case Keyboard.KEY_K:addKey();return true;
            case Keyboard.KEY_T:addTitle();return true;
            case Keyboard.KEY_M:mark(1);return true;
            case Keyboard.KEY_N:mark(-1);return true;
            case Keyboard.KEY_DELETE:case Keyboard.KEY_BACK:remove();return true;
            case Keyboard.KEY_H:case Keyboard.KEY_F1:bare=!bare;return true;
            default:return free&&(code==Keyboard.KEY_W||code==Keyboard.KEY_A||code==Keyboard.KEY_S||code==Keyboard.KEY_D||code==Keyboard.KEY_Q||code==Keyboard.KEY_E||code==Keyboard.KEY_LSHIFT);
        }
    }
    @Override public void handleMouse(){
        int wheel=Mouse.getEventDWheel();
        float x=(Mouse.getEventX()+.5f)/u,y=(pixelsY-1-Mouse.getEventY()+.5f)/u;
        if(wheel!=0&&!covered()&&!dragging()&&!bare&&y>H-LOW){
            double turn=wheel/120.0;
            if(shift())scroll-=turn*120/zoom;
            else{double at=scroll+(x-laneX)/zoom;zoom*=Math.pow(1.25,turn);zoomed=true;limit();scroll=at-(x-laneX)/zoom;}
            limit();
            return;
        }
        if(wheel!=0&&!covered()&&shown().view==Replay.FREE&&(bare||x<W-SIDE)){
            if(ctrl()){fly();double[] eye=film.replay().eye();eye[6]=Math.max(5,Math.min(150,(eye[6]>0?eye[6]:film.replay().pose()[6])-wheel/120.0*3));}
            else{pace=Math.max(.5,Math.min(80,pace*Math.pow(1.2,wheel/120.0)));say("Camera speed "+number(pace,1));}
            return;
        }
        super.handleMouse();
    }

    // ---- cutting

    private void split(){
        double at=here();
        int i=project().at(at);
        double cut=project().source(i,at);
        Project.Part p=project().parts.get(i);
        if(cut-p.from<2||p.to-cut<2){say("There is nothing to split here.");return;}
        edit(null,()->{
            Project.Part b=copy(p);
            p.to=cut;p.fadeOut=0;b.from=cut;b.fadeIn=0;b.cross=0;
            project().parts.add(i+1,b);
            part=i+1;
        });
    }
    private static Project.Part copy(Project.Part p){
        Project one=new Project();one.parts.add(p);
        try{return Project.of(one.text()).parts.get(0);}catch(IOException never){throw new IllegalStateException(never);}
    }
    private void copy(){
        if(page==5&&caption()!=null){edit(null,()->{Project one=project();try{Project.Title t=Project.of(one.text()).titles.get(caption);double by=t.to-t.from;t.from+=by;t.to+=by;one.titles.add(++caption,t);}catch(IOException never){/* it is the same text */}});return;}
        edit(null,()->{Project.Part p=copy(part());p.cross=0;project().parts.add(part+1,p);part++;});
    }
    private void trim(boolean start){
        double at=source();
        Project.Part p=part();
        edit(null,()->{if(start)p.from=Math.min(at,p.to-5);else p.to=Math.max(at,p.from+5);});
        seek(start?project().start(part):project().start(part)+p.length()-.01);
    }
    private void remove(){
        if(page==5&&caption()!=null){edit(null,()->project().titles.remove(caption));caption=-1;return;}
        if(page==1&&key()!=null){edit(null,()->part().keys.remove(key));key=-1;return;}
        if(range()){cutOut();return;}
        if(project().parts.size()==1){say("This is the only clip.");return;}
        edit(null,()->project().parts.remove(part));
    }
    /** A stretch of the time line, chosen by dragging over the numbers with Shift. */
    private double pickA=-1,pickB=-1;
    double[] stretch(){return range()?new double[]{Math.min(pickA,pickB),Math.max(pickA,pickB)}:null;}
    /** What was said last, for a panel that lies over the usual place. */
    String words(){return super.notice();}
    private boolean range(){return pickA>=0&&Math.abs(pickB-pickA)>=2;}
    private void cutOut(){
        double a=Math.min(pickA,pickB),b=Math.max(pickA,pickB);
        pickA=pickB=-1;
        edit(null,()->{
            List<Project.Part> out=new ArrayList<>();
            Project p=project();
            for(int i=0;i<p.parts.size();i++){
                Project.Part one=p.parts.get(i);
                double s=p.start(i),e=s+one.length();
                if(e<=a||s>=b){out.add(one);continue;}
                double ca=one.from+(a-s)*one.speed,cb=one.from+(b-s)*one.speed;
                if(a-s>=5){Project.Part l=copy(one);l.to=ca;l.fadeOut=0;out.add(l);}
                if(e-b>=5){Project.Part r=copy(one);r.from=cb;r.fadeIn=0;r.cross=0;out.add(r);}
            }
            if(out.isEmpty()){say("Something has to stay.");return;}
            p.parts.clear();p.parts.addAll(out);
        });
        seek(a);
    }
    private void mark(int way){
        double now=here(),best=-1;
        for(int i=0;i<project().parts.size();i++){
            Project.Part p=project().parts.get(i);
            for(Source.Mark m:film.sources.get(p.file).marks){
                if(m.kind>=Source.PAUSE||m.tick<p.from||m.tick>=p.to)continue;
                double at=project().video(i,Math.max(p.from,m.tick-40));
                if(way>0?at>now+2&&(best<0||at<best):at<now-2&&at>best)best=at;
            }
        }
        if(best>=0)seek(best);else say(way>0?"No mark after this.":"No mark before this.");
    }

    // ---- the camera's way

    private void addKey(){
        page=1;
        part=film.part();
        Project.Part p=part();
        if(p.view!=Replay.FREE){view(Replay.FREE);say("Free camera. Fly to a place, then add a point.");return;}
        double at=source();
        double[] e=film.replay().pose();
        edit(null,()->{
            int i=0;
            while(i<p.keys.size()&&p.keys.get(i).at<at-.5)i++;
            Project.Key k=i<p.keys.size()&&Math.abs(p.keys.get(i).at-at)<=.5?p.keys.get(i):new Project.Key();
            if(!p.keys.contains(k)){k.at=at;p.keys.add(i,k);}
            put(k,e);
            key=i;
        });
        film.replay().flying=false;
    }
    private void put(Project.Key k,double[] e){k.x=e[0];k.y=e[1];k.z=e[2];k.yaw=e[3];k.pitch=e[4];k.roll=e[5];k.fov=film.replay().eye()[6]>0||k.fov>0?e[6]:0;k.player=false;}
    @Override public void world(){
        Project.Part p=shown();
        if(bare||page!=1||film.playing()||p.keys.isEmpty())return;
        double[] e=film.replay().pose();
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT|GL11.GL_CURRENT_BIT|GL11.GL_LINE_BIT|GL11.GL_DEPTH_BUFFER_BIT|GL11.GL_POINT_BIT|GL11.GL_TEXTURE_BIT);
        GL11.glPushMatrix();
        try{
            GL11.glDisable(GL11.GL_TEXTURE_2D);GL11.glDisable(GL11.GL_LIGHTING);GL11.glDisable(GL11.GL_FOG);GL11.glDisable(GL11.GL_DEPTH_TEST);GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_LINE_SMOOTH);GL11.glEnable(GL11.GL_BLEND);GL11.glBlendFunc(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA);
            // The camera looks from the height of its eyes.
            float up=Moment.sameVersion()?1.62f:0;
            GL11.glLineWidth(3);GL11.glColor4f(.9f,.15f,.2f,.85f);
            GL11.glBegin(GL11.GL_LINE_STRIP);
            Project.Key first=p.keys.get(0),last=p.keys.get(p.keys.size()-1);
            int steps=(int)Math.max(2,Math.min(600,last.at-first.at));
            for(int i=0;i<=steps;i++){
                double[] q=Project.camera(p,first.at+(last.at-first.at)*i/steps,()->e,70);
                GL11.glVertex3d(q[0]-e[0],q[1]-e[1]+up,q[2]-e[2]);
            }
            GL11.glEnd();
            for(int i=0;i<p.keys.size();i++){
                Project.Key k=p.keys.get(i);
                if(k.player)continue;
                GL11.glPointSize(i==key?14:9);
                if(i==key)GL11.glColor4f(1,1,1,1);else GL11.glColor4f(1,.45f,.45f,1);
                GL11.glBegin(GL11.GL_POINTS);GL11.glVertex3d(k.x-e[0],k.y-e[1]+up,k.z-e[2]);GL11.glEnd();
            }
        }finally{GL11.glPopMatrix();GL11.glPopAttrib();}
    }

    // ---- titles

    private void addTitle(){
        page=5;
        edit(null,()->{
            Project.Title t=new Project.Title();
            t.from=here();t.to=Math.min(project().length(),t.from+60);
            if(t.to-t.from<20)t.from=Math.max(0,t.to-60);
            project().titles.add(t);caption=project().titles.size()-1;
        });
        // Past its fade, so it can be seen.
        seek(caption().from+Math.min(caption().fade*20+.5,(caption().to-caption().from)/2));
        captionShown=null;
        type(captionBox);captionBox.selectAll();
    }

    // ---- typing numbers

    private final StudioTextInput nameBox=new StudioTextInput(60,"Name"),captionBox=new StudioTextInput(80,"Your words"),valueBox=new StudioTextInput(8,"");
    private Object captionShown;
    private String valueKey;
    private DoubleConsumer valueSet;
    private void entered(){
        String text=valueBox.getText().replace(',','.').replaceAll("[^0-9.\\-]","");
        DoubleConsumer set=valueSet;
        valueKey=null;valueSet=null;type(null);
        try{if(set!=null&&!text.isEmpty())set.accept(Double.parseDouble(text));}catch(NumberFormatException odd){say("That is not a number.");}
    }
    /** A number you can click and type. */
    private void value(String k,String shown,float right,float y,float w,double now,DoubleConsumer set){
        if(k.equals(valueKey)&&typing()==valueBox){field("value",valueBox,right-w,y,w,38,null);return;}
        boolean hot=over(right-w,y,w,38);
        forge.slot("v"+k,right-w,y,w,38,11,true,hot);
        Iron.center(shown,right-w,w,y+19,19,Iron.BOLD,hot?Iron.LIT:Iron.INK);
        hit("v"+k,right-w,y,w,38,()->{valueKey=k;valueSet=set;valueBox.setText(number(now,2));type(valueBox);valueBox.selectAll();}).shape(11,true);
    }
    static String number(double v,int digits){
        String s=String.format(java.util.Locale.ROOT,"%."+digits+"f",v);
        return s.indexOf('.')<0?s:s.replaceAll("0+$","").replaceAll("\\.$","");
    }

    // ---- the picture

    private float[] stage={0,0,1,1};
    @Override public float[] stage(){return bare||film.export!=null?null:stage;}
    private void arrange(){
        // As large as fits between the head, the side and the time line, in the shape of the video.
        float x=20,y=HEAD+8,w=W-SIDE-40,h=H-LOW-HEAD-20,shape=video.shape();
        float pw=Math.min(w,h*shape),ph=pw/shape;
        stage=new float[]{Math.round((x+(w-pw)/2)*u),Math.round((y+(h-ph)/2)*u),Math.max(1,Math.round(pw*u)),Math.max(1,Math.round(ph*u))};
    }

    @Override void paint(){
        arrange();
        if(film.export!=null){video.making(film.export);return;}
        if(bare){
            hit("look",0,0,W,H,this::tapped).quiet().drag(camera);
            Iron.text("H shows the editor",24,H-26,18,Iron.THIN,Iron.tint(Iron.INK,.35f));
            return;
        }
        boolean under=covered();
        cover(under);
        float sx=stage[0]/u,sy=stage[1]/u,sw=stage[2]/u,sh=stage[3]/u;
        hit("look",sx,sy,sw,sh,this::tapped).quiet().drag(page==5&&caption()!=null?carry(sx,sy,sw,sh):camera);
        head();
        side();
        lower();
        if(!under)return;
        cover(false);
        dim(.55f);
        hit("veil",0,0,W,H,()->{}).quiet();
        if(video.open)video.paint();
        else if(adding)adding();
        else leaving();
    }
    private final Drag camera=new Drag(){
        float x0,y0;boolean moved;
        @Override public void to(float x,float y){if(!turning){x0=x;y0=y;moved=false;}moved|=Math.abs(x-x0)+Math.abs(y-y0)>6;look(x,y);}
        @Override public void end(){turning=false;if(!moved)tapped();}
    };
    private Drag carry(float sx,float sy,float sw,float sh){
        Project.Title t=caption();
        float[] grab={Float.NaN,0};
        return new Drag(){
            @Override public void to(float x,float y){
                float a=(x-sx)/sw,b=(y-sy)/sh;
                if(Float.isNaN(grab[0])){grab[0]=t.x-a;grab[1]=t.y-b;return;}
                if(Math.abs(a+grab[0]-t.x)+Math.abs(b+grab[1]-t.y)<.002f)return;
                edit("carry",()->{
                    t.x=Math.max(0,Math.min(1,a+grab[0]));t.y=Math.max(0,Math.min(1,b+grab[1]));
                    if(Math.abs(t.x-.5f)<.012f)t.x=.5f;
                    if(Math.abs(t.y-.5f)<.012f)t.y=.5f;
                });
            }
        };
    }
    private void tapped(){if(shown().view!=Replay.FREE)play();}

    private void head(){
        Iron.fill(0,0,W,HEAD,0xf00c0c0e);
        float x=18;
        x+=word("list","Back to clips",x,12,46,false,this::back)+16;
        field("nameBox",nameBox,x,13,300,44,null);x+=312;
        x+=word("save",changed()?"Save project":"Saved",x,12,46,false,this::save)+10;
        ghost("undo","undo","Undo (Ctrl+Z)",x,11,48,24,undo.isEmpty()?Iron.DIM:Iron.MUTED,false,()->step(undo,redo));x+=50;
        ghost("redo","redo","Redo (Ctrl+Y)",x,11,48,24,redo.isEmpty()?Iron.DIM:Iron.MUTED,false,()->step(redo,undo));
        ghost("bare","wide","Only the picture (H)",W-SIDE-62,11,48,24,Iron.MUTED,false,()->bare=true);
        word("make","Make a video",W-18-wide("Make a video"),12,46,true,()->{film.play(false);type(null);video.show();});
    }

    // ---- the side

    private float py,pw,px;
    private void side(){
        float x=W-SIDE,y=HEAD,h=H-LOW-HEAD;
        Iron.fill(x,y,SIDE,h,0xf0101013);
        float at=x+12;
        for(int i=0;i<PAGES.length;i++){
            int one=i;
            float w=(SIDE-24)/PAGES.length;
            if(page==i)forge.chosen("page",at+2,y+10,w-4,40);
            forge.tab("page"+PAGES[i],PAGES[i],at+2,y+10,w-4,40,18,page==i,over(at,y+10,w,40));
            hit("page"+PAGES[i],at+2,y+10,w-4,40,()->{if(page!=one)side.set(0);page=one;type(null);}).shape(13,true);
            at+=w;
        }
        px=x+20;pw=SIDE-56;
        float top=y+60,start=open(side,px-6,top,pw+12,h-68,tall);
        py=start+8;
        switch(page){
            case 0:clipPage();break;
            case 1:cameraPage();break;
            case 2:lookPage();break;
            case 3:hudPage();break;
            case 4:soundPage();break;
            default:titlePage();
        }
        tall=py-start+12;
        shut(W-24);
    }
    private float tall;
    private void label(String text){if(seen(py,30))Iron.text(text,px,py+12,19,Iron.BOLD,Iron.MUTED);py+=30;}
    private void help(String text){int n=Iron.lines(text,px,py+10,pw,17,22,Iron.THIN,0,6);if(seen(py,n*22))Iron.lines(text,px,py+10,pw,17,22,Iron.THIN,Iron.SOFT,6);py+=n*22+10;}
    /** Words next to each other, in more lines when they do not fit. */
    private void choose(String group,String[] names,int chosen,java.util.function.IntConsumer set){
        float x=px;
        for(int i=0;i<names.length;i++){
            float w=Math.min(pw,Iron.width(names[i],18,Iron.BOLD)+26);
            if(x+w>px+pw){x=px;py+=44;}
            int one=i;
            if(seen(py,38)){if(i==chosen)chip(x,py,w);forge.tab(group+names[i],Iron.fit(names[i],w-14,18,Iron.BOLD),x,py,w,38,18,i==chosen,over(x,py,w,38));}
            hit(group+names[i],x,py,w,38,()->set.accept(one)).shape(12,true);
            x+=w+6;
        }
        py+=52;
    }
    private static void chip(float x,float y,float w){Iron.fill(x+3,y,w-6,38,Iron.tint(Iron.AIM,.85f));Iron.fill(x,y+3,w,32,Iron.tint(Iron.AIM,.85f));}
    private void amount(String k,String title,double now,double low,double high,double step,String shown,DoubleConsumer set){
        if(seen(py,80)){Iron.text(title,px,py+20,19,Iron.BOLD,Iron.MUTED);value(k,shown,px+pw,py,96,now,v->edit(k,()->set.accept(Math.max(low,Math.min(high,v)))));}
        float y=py+54,w=pw;
        boolean mine=held(k),hot=over(px,y-18,w,36);
        if(seen(py,80))forge.slider(k,px,y,w,(float)Math.max(0,Math.min(1,(now-low)/(high-low))),hot,mine);
        hit(k,px,y-18,w,36,null).nudge(d->edit(k,()->set.accept(Math.max(low,Math.min(high,now+d*step))))).drag((mx,my)->{
            double v=low+Math.max(0,Math.min(1,(mx-px-9)/(w-18)))*(high-low);
            double to=Math.round(v/step)*step;
            if(Math.abs(to-now)>1e-9)edit(k,()->set.accept(Math.max(low,Math.min(high,to))));
        });
        py+=86;
    }
    private void toggle(String k,String title,boolean on,Runnable run){
        boolean hot=over(px,py,pw,46);
        if(seen(py,46)){Iron.text(title,px,py+22,19,Iron.BOLD,hot?Iron.LIT:Iron.LABEL);forge.toggle(k,px+pw-74,py+4,on,hot);}
        hit(k,px,py,pw,46,()->edit(null,run));
        py+=52;
    }
    private void wideKey(String k,String text,boolean on,Runnable run){button(k,text,px,py,pw,46,20,on,run);py+=58;}
    private static int at(double[] list,double v){for(int i=0;i<list.length;i++)if(Math.abs(list[i]-v)<1e-6)return i;return -1;}

    private void clipPage(){
        Project.Part p=part();
        Source s=film.sources.get(p.file);
        String name=s.file.name()==null?s.file.place:s.file.name();
        if(seen(py,50)){Iron.text(Iron.fit(name,pw,22,Iron.BOLD),px,py+12,22,Iron.BOLD,Iron.INK);Iron.text("Clip "+(part+1)+" of "+project().parts.size()+", "+Clips.length(p.length()),px,py+38,17,Iron.THIN,Iron.SOFT);}
        py+=62;
        label("Speed");
        float y=py;
        choose("speed",SPEEDS,at(SPEED,p.speed),i->speed(SPEED[i]));
        if(seen(y,38))value("speedv",number(p.speed,2)+"x",px+pw,y,82,p.speed,v->speed(Math.max(.05,Math.min(16,v))));
        label("Seen from");
        choose("view",VIEWS,p.view,this::view);
        if(part>0){label("Change from the clip before");choose("cross",CROSSES,at(CROSS,p.cross),i->edit(null,()->p.cross=CROSS[i]));}
        amount("fadeIn","Fade in",p.fadeIn,0,5,.1,p.fadeIn==0?"Off":number(p.fadeIn,1)+" s",v->p.fadeIn=v);
        amount("fadeOut","Fade out",p.fadeOut,0,5,.1,p.fadeOut==0?"Off":number(p.fadeOut,1)+" s",v->p.fadeOut=v);
        amount("fov","Field of view",p.fov==0?29:p.fov,29,130,1,p.fov==0?"Yours":p.fov+"",v->p.fov=v<30?0:(int)Math.round(v));
        if(project().parts.size()>1)wideKey("all","Same look, HUD and sound for all clips",false,()->{
            edit(null,()->{for(Project.Part q:project().parts)if(q!=p){q.fov=p.fov;q.hud=p.hud;q.freeHud=p.freeHud;q.hide=p.hide;q.mods=new ArrayList<>(p.mods);q.scale=p.scale;q.time=p.time;q.look=p.look;q.packs=p.packs==null?null:new ArrayList<>(p.packs);q.volume=p.volume;q.mute=p.mute;q.volumes=p.volumes.clone();}});
            say("All clips look and sound like this one now.");
        });
    }
    private void speed(double to){double at=source();edit("speed",()->part().speed=to);seek(project().video(part,at));}

    private void cameraPage(){
        Project.Part p=part();
        if(p.view!=Replay.FREE){
            help("Put the camera anywhere, or let it fly from point to point while the clip plays.");
            wideKey("free","Use the free camera",true,()->{if(film.part()!=part)seek(project().start(part));view(Replay.FREE);});
            return;
        }
        help("Drag in the picture to look, W A S D, Space and Shift to fly, Q and E to tilt. The wheel sets the speed, with Ctrl it zooms.");
        wideKey("addkey","Add a point here (K)",true,this::addKey);
        if(!p.keys.isEmpty()){
            if(film.replay().flying&&film.part()==part)wideKey("onway","Back to the camera's way",false,()->film.replay().flying=false);
            label("Way between the points");
            choose("path",PATHS,p.path,i->edit(null,()->p.path=i));
            label(p.keys.size()+(p.keys.size()==1?" point":" points"));
            for(int i=0;i<p.keys.size();i++){
                int one=i;
                Project.Key k=p.keys.get(i);
                boolean hot=over(px,py,pw-50,40),in=k.at>=p.from&&k.at<=p.to;
                if(seen(py,40)){
                    if(i==key)chip(px,py+1,pw-50);else forge.shade("key"+i,px,py,pw-50,40,12,hot,.6f);
                    Iron.text((i+1)+".  "+time(project().video(part,k.at))+(k.player?"   In the player's eyes":"")+(in?"":"   outside the cut"),px+14,py+20,18,Iron.BOLD,i==key?Iron.ON:hot?Iron.LIT:Iron.INK);
                }
                hit("key"+i,px,py,pw-50,40,()->{key=key==one?-1:one;film.replay().flying=false;if(in)seek(project().video(part,k.at));}).shape(12,true);
                ghost("keybin"+i,"trash","Delete",px+pw-44,py-1,42,22,Iron.MUTED,false,()->{edit(null,()->p.keys.remove(one));key=-1;});
                py+=44;
            }
            py+=8;
            Project.Key k=key();
            if(k!=null){
                label("Point "+(key+1)+", on the way to the next");
                choose("ease",EASES,k.ease,i->edit(null,()->k.ease=i));
                toggle("eyes","In the player's eyes",k.player,()->k.player=!k.player);
                if(!k.player){
                    amount("roll","Tilt",k.roll,-180,180,1,number(k.roll,0)+"",v->k.roll=v);
                    amount("keyfov","Field of view",k.fov==0?29:k.fov,5,150,1,k.fov==0?"Usual":number(k.fov,0),v->k.fov=v);
                    wideKey("here","Put this point where the camera is",false,()->{double[] e=film.replay().pose();edit(null,()->put(k,e));film.replay().flying=false;});
                }
            }
        }
        amount("pace","Flying speed",Math.min(40,pace),.5,40,.5,number(pace,1),v->pace=v);
        toggle("walls","Stop at walls",walls,()->walls=!walls);
        toggle("freehud","HUD in the free camera",p.freeHud,()->p.freeHud=!p.freeHud);
        wideKey("level","Level the camera",false,()->{fly();film.replay().eye()[5]=0;});
    }
    static String time(double ticks){double s=Math.max(0,ticks)/20;return (int)(s/60)+":"+String.format(java.util.Locale.ROOT,"%05.2f",s%60);}

    private List<String> packs;
    private void lookPage(){
        Project.Part p=part();
        toggle("owntime","Own time of day",p.time>=0,()->p.time=p.time>=0?-1:12*60);
        if(p.time>=0)amount("time","Time",p.time,0,1439,15,String.format("%02d:%02d",p.time/60,p.time%60),v->p.time=(int)Math.round(v));
        label("Colors");
        String[] looks=new String[WorldColor.LOOKS.length+1];
        looks[0]="As set in Mods";System.arraycopy(WorldColor.LOOKS,0,looks,1,WorldColor.LOOKS.length);
        choose("look",looks,p.look+1,i->edit(null,()->p.look=i-1));
        label("Resource packs");
        toggle("ownpacks","Other packs for this clip",p.packs!=null,()->{p.packs=p.packs==null?new ArrayList<>():null;});
        if(p.packs==null)return;
        if(packs==null)packs=Moment.allPacks(minecraft);
        if(packs.isEmpty())help("You have no packs.");
        for(String pack:packs){
            boolean on=p.packs.contains(pack);
            String name=pack.replaceAll("\\u00a7.","").replaceAll("\\.zip$","");
            int nth=p.packs.indexOf(pack);
            toggle("pack"+pack,Iron.fit((on&&p.packs.size()>1?(p.packs.size()-nth)+".  ":"")+name,pw-90,19,Iron.BOLD),on,()->{if(on)p.packs.remove(pack);else p.packs.add(pack);});
        }
        help("The one you turn on last is on top. Changing packs takes the game a moment.");
    }

    private void hudPage(){
        Project.Part p=part();
        toggle("hud","Show the HUD",p.hud,()->p.hud=!p.hud);
        label("HUD size");
        choose("scale",new String[]{"Yours","1","2","3","4","5"},p.scale,i->edit(null,()->p.scale=i));
        label("Show");
        for(int i=0;i<Project.PARTS.length;i++){
            int bit=1<<i;
            if(bit==Project.TITLE&&!Moment.sameVersion())continue;
            toggle("part"+i,Project.PARTS[i],(p.hide&bit)==0,()->p.hide^=bit);
        }
        if((p.hide&Project.MODS)!=0)return;
        List<HudProfiles.Widget> on=new ArrayList<>();
        for(HudProfiles.Widget w:HudProfiles.Widget.values())if(HudProfiles.get().enabled(w))on.add(w);
        if(on.isEmpty())return;
        label("Parts of Gore HUD");
        for(HudProfiles.Widget w:on)toggle("mod"+w.name(),w.label,!p.mods.contains(w.name()),()->{if(!p.mods.remove(w.name()))p.mods.add(w.name());});
    }

    private void soundPage(){
        Project.Part p=part();
        Source s=film.sources.get(p.file);
        toggle("mute","Sound of this clip",!p.mute,()->p.mute=!p.mute);
        amount("volume","Volume",p.volume*100,0,200,5,Math.round(p.volume*100)+"%",v->p.volume=(float)(v/100));
        label("Each kind");
        for(int k=0;k<Project.GROUPS.length;k++){
            int i=(k+9)%10;
            if(i==Project.VOICE&&!s.talks())continue;
            amount("group"+i,Project.GROUPS[i],p.volumes[i]*100,0,200,5,Math.round(p.volumes[i]*100)+"%",v->p.volumes[i]=(float)(v/100));
        }
        if(!s.talks())help("There is no microphone in this clip. You can turn it on in Mods, Clips, for the next ones.");
    }

    private void titlePage(){
        wideKey("addtitle","Add a title here (T)",true,this::addTitle);
        List<Project.Title> all=project().titles;
        for(int i=0;i<all.size();i++){
            int one=i;
            Project.Title t=all.get(i);
            boolean hot=over(px,py,pw-50,40);
            if(seen(py,40)){
                if(i==caption)chip(px,py+1,pw-50);else forge.shade("title"+i,px,py,pw-50,40,12,hot,.6f);
                Iron.text(Iron.fit(time(t.from)+"   "+t.text,pw-78,18,Iron.BOLD),px+14,py+20,18,Iron.BOLD,i==caption?Iron.ON:hot?Iron.LIT:Iron.INK);
            }
            hit("title"+i,px,py,pw-50,40,()->{caption=caption==one?-1:one;captionShown=null;if(caption>=0)seek(t.from+Math.min((t.to-t.from)/2,20));}).shape(12,true);
            ghost("titlebin"+i,"trash","Delete",px+pw-44,py-1,42,22,Iron.MUTED,false,()->{edit(null,()->all.remove(one));caption=-1;});
            py+=44;
        }
        py+=8;
        Project.Title t=caption();
        if(t==null){if(all.isEmpty())help("Words over the picture. Drag them where you want them.");return;}
        if(captionShown!=t&&typing()!=captionBox||captionShown==null){captionShown=t;captionBox.setText(t.text);}
        field("captionBox",captionBox,px,py,pw,48,null);py+=62;
        label("Letters");choose("font",FONTS,t.font,i->edit(null,()->t.font=i));
        label("Behind them");choose("backs",BACKS,t.back,i->edit(null,()->t.back=i));
        label("Color");
        float x=px;
        for(int i=0;i<COLORS.length;i++){
            int c=COLORS[i];
            if(seen(py,38)){Iron.fill(x,py,38,38,c);Iron.frame(x-2,py-2,42,42,c==t.color?3:1,c==t.color?Iron.LIT:Iron.DIM);}
            hit("color"+i,x,py,38,38,()->edit(null,()->t.color=c)).shape(4,true);
            x+=50;
        }
        py+=54;
        amount("tsize","Size",t.size*100,2,40,.5,number(t.size*100,1),v->t.size=(float)(v/100));
        amount("tx","From left",t.x*100,0,100,1,Math.round(t.x*100)+"%",v->t.x=(float)(v/100));
        amount("ty","From top",t.y*100,0,100,1,Math.round(t.y*100)+"%",v->t.y=(float)(v/100));
        amount("tfade","Fade",t.fade,0,3,.05,t.fade==0?"Off":number(t.fade,2)+" s",v->t.fade=(float)v);
        double end=project().length()/20;
        amount("tfrom","Starts at",t.from/20,0,end,.05,number(t.from/20,2)+" s",v->{double l=t.to-t.from;t.from=v*20;t.to=t.from+l;});
        amount("tlong","Stays for",(t.to-t.from)/20,.1,Math.max(1,Math.min(30,end)),.05,number((t.to-t.from)/20,2)+" s",v->t.to=t.from+v*20);
    }

    // ---- the time line

    private double scroll,zoom=1;
    private boolean zoomed;
    private float laneX,laneW;
    private void limit(){
        double all=Math.max(1,project().length()),fit=laneW/all;
        zoom=Math.max(fit,Math.min(40,zoom));
        if(zoom<=fit*1.001)zoomed=false;
        scroll=Math.max(0,Math.min(all-laneW/zoom,scroll));
    }
    private float x(double at){return laneX+(float)((at-scroll)*zoom);}
    private double when(float x){return scroll+(x-laneX)/zoom;}

    private void lower(){
        float y=H-LOW;
        Iron.fill(0,y,W,LOW,0xf00c0c0e);
        float row=y+12,at=18;
        icon("play",film.playing()?"pause":"play",film.playing()?"Pause":"Play",at,row,50,true,this::play);at+=62;
        String now=time(here()),all=" / "+Clips.length(project().length());
        Iron.text(now,at,row+25,23,Iron.BOLD,Iron.INK);
        Iron.text(all,at+Iron.width("00:00.00",23,Iron.BOLD)+4,row+25,19,Iron.THIN,Iron.SOFT);
        at+=214;
        at+=word("split","Split",at,row+2,46,false,this::split)+8;
        at+=word("dup","Duplicate",at,row+2,46,false,this::copy)+8;
        if(range())at+=word("cutout","Cut out",at,row+2,46,true,this::cutOut)+8;
        else at+=word("del","Delete",at,row+2,46,false,()->{key=-1;caption=-1;remove();})+8;
        at+=word("startcut","Start here",at,row+2,46,false,()->trim(true))+8;
        at+=word("endcut","End here",at,row+2,46,false,()->trim(false))+8;
        at+=word("addclip","Add a clip",at,row+2,46,false,()->{film.play(false);adding=true;picked=null;find();})+8;
        boolean marks=false;
        for(Project.Part p:project().parts)for(Source.Mark m:film.sources.get(p.file).marks)marks|=m.kind<Source.PAUSE;
        if(marks&&at+wide("Next mark")<W-18)word("nextmark","Next mark",at,row+2,46,false,()->mark(1));

        laneX=18;laneW=W-36;
        if(!zoomed){zoom=laneW/Math.max(1,project().length());scroll=0;}
        limit();
        if(film.playing()&&zoomed&&(here()<scroll||x(here())>laneX+laneW-40)){scroll=here()-60/zoom;limit();}
        float ruler=y+74,clips=ruler+28,lane=clips+74;
        // Seconds
        double step=1;
        for(double s:new double[]{.25,.5,1,2,5,10,15,30,60,120,300})if(s*20*zoom>=86){step=s;break;}else step=s;
        Iron.clip(laneX-4,ruler-4,laneW+8,LOW-72);
        for(double s=Math.ceil(scroll/20/step)*step;x(s*20)<laneX+laneW;s+=step){
            float sx=x(s*20);
            Iron.fill(sx,ruler+18,1.5f,8,Iron.DIM);
            Iron.text(step<1?number(s,2):Clips.length(s*20),sx+5,ruler+12,15,Iron.THIN,Iron.SOFT);
        }
        hit("ruler",laneX-4,ruler-4,laneW+8,30,null).quiet().drag(new Drag(){
            boolean began,picking;
            @Override public void to(float mx,float my){
                double t=Math.max(0,Math.min(project().length(),when(mx)));
                if(!began){began=true;picking=shift();pickA=picking?t:-1;pickB=pickA;}
                if(picking)pickB=t;
                seek(t);
            }
        });
        // Clips
        Project pr=project();
        for(int i=0;i<pr.parts.size();i++)if(ghost!=i)clip(i,x(pr.start(i)),clips);
        if(range()){float a=x(Math.min(pickA,pickB)),b=x(Math.max(pickA,pickB));Iron.fill(a,ruler,b-a,clips+66-ruler,Iron.tint(Iron.AIM,.35f));}
        if(ghost>=0){
            float gx=ghostX-ghostBy;
            clip(ghost,gx,clips-6);
            int to=slot();
            float mark=x(to>=pr.parts.size()?pr.length():pr.start(to));
            Iron.fill(mark-2,clips-4,4,76,Iron.LIT);
        }
        // Camera points and titles under the clips
        Project.Part chosen=part();
        for(int i=0;i<chosen.keys.size();i++){
            Project.Key k=chosen.keys.get(i);
            if(k.at<chosen.from||k.at>chosen.to)continue;
            int one=i;
            float kx=x(pr.video(part,k.at));
            Iron.icon("bolt",kx-10,lane+1,20,i==key?Iron.LIT:Iron.ON==Iron.LIT?Iron.INK:Iron.WARN);
            hit("lanekey"+i,kx-11,lane-2,22,26,null).quiet().drag(new Drag(){
                boolean began;
                @Override public void to(float mx,float my){
                    if(!began){began=true;key=one;page=1;return;}
                    double low=one>0?chosen.keys.get(one-1).at+1:chosen.from,high=one+1<chosen.keys.size()?chosen.keys.get(one+1).at-1:chosen.to-.01;
                    edit("dragkey",()->k.at=Math.max(low,Math.min(high,pr.source(part,when(mx)))));
                    seek=pr.video(part,k.at);
                }
            });
        }
        float words=lane+28;
        for(int i=0;i<pr.titles.size();i++){
            int one=i;
            Project.Title t=pr.titles.get(i);
            float a=x(t.from),b=Math.max(a+14,x(t.to));
            Iron.fill(a,words,b-a,28,i==caption?Iron.tint(Iron.AIM,1):0xff2a3550);
            Iron.frame(a,words,b-a,28,1.5f,i==caption?Iron.LIT:0xff56688f);
            if(b-a>30)Iron.text(Iron.fit(t.text,b-a-16,16,Iron.BOLD),a+8,words+14,16,Iron.BOLD,Iron.LIT);
            hit("lanetitle"+i,a,words,b-a,28,null).quiet().drag(new Drag(){
                double grab;int how=-1;
                @Override public void to(float mx,float my){
                    double at=when(mx);
                    if(how<0){how=mx-a<9?1:b-mx<9?2:0;grab=at-t.from;caption=one;captionShown=null;page=5;return;}
                    if(Math.abs(at-grab-t.from)<.3&&how==0)return;
                    edit("dragtitle",()->{
                        double l=t.to-t.from,end=pr.length();
                        if(how==1)t.from=Math.max(0,Math.min(t.to-4,at));
                        else if(how==2)t.to=Math.max(t.from+4,Math.min(end,at));
                        else{t.from=Math.max(0,Math.min(end-4,at-grab));t.to=t.from+l;}
                    });
                }
            });
        }
        float head=x(here());
        Iron.fill(head-1.5f,ruler,3,words+30-ruler,Iron.LIT);
        Iron.fill(head-6,ruler-2,12,9,Iron.LIT);
        Iron.unclip();
        // Where the part that is shown lies in all of it
        float bar=H-18;
        Iron.fill(laneX,bar,laneW,8,0xff1b1b1f);
        double allT=Math.max(1,pr.length());
        float bw=(float)(laneW*Math.min(1,laneW/zoom/allT)),bx=laneX+(float)(scroll/allT*laneW);
        Iron.fill(bx,bar,bw,8,held("bar")||over(laneX,bar-6,laneW,18)?Iron.MUTED:Iron.DIM);
        hit("bar",laneX,bar-6,laneW,18,null).quiet().drag((mx,my)->{scroll=(mx-laneX-bw/2)/laneW*allT;limit();});
    }

    /** A clip that is being carried to another place. */
    private int ghost=-1;
    private float ghostX,ghostBy;
    private int slot(){
        Project pr=project();
        double middle=when(ghostX-ghostBy)+pr.parts.get(ghost).length()/2;
        int to=0;
        while(to<pr.parts.size()&&pr.start(to)+pr.parts.get(to).length()/2<middle)to++;
        return to;
    }
    private void drop(){
        int from=ghost,to=slot();
        ghost=-1;
        if(to==from||to==from+1)return;
        edit(null,()->{Project.Part p=project().parts.remove(from);int i=to>from?to-1:to;project().parts.add(i,p);part=i;});
    }
    private void clip(int i,float x,float y){
        Project pr=project();
        Project.Part p=pr.parts.get(i);
        float w=(float)(p.length()*zoom),h=64;
        if(x+w<laneX||x>laneX+laneW)return;
        boolean on=i==part;
        Iron.fill(x+1,y,w-2,h,on?0xff5a1a22:0xff2b2b31);
        Iron.frame(x+1,y,w-2,h,on?2.5f:1.5f,on?Iron.AIM|0xff000000:0xff4a4a52);
        Source s=film.sources.get(p.file);
        // Fades as slopes
        int shade=0x90000000;
        float in=(float)Math.min(w,p.fadeIn*20*zoom),out=(float)Math.min(w,p.fadeOut*20*zoom),cross=(float)(pr.cross(i)*zoom);
        if(in>2)Iron.fill(x+1,y,in,h,shade,0,0,shade);
        if(out>2)Iron.fill(x+w-out,y,out,h,0,shade,shade,0);
        if(cross>2)Iron.fill(x+1,y,cross,h,0x60ffffff,0,0,0x60ffffff);
        for(Source.Mark m:s.marks){
            if(m.kind>=Source.PAUSE||m.tick<p.from||m.tick>=p.to)continue;
            float mx=x+(float)((m.tick-p.from)/p.speed*zoom);
            Iron.fill(mx-1,y+2,2,h-4,m.kind==Source.KEY?0xffffd23f:0xffff6b6b);
            if(over(mx-6,y,12,h)&&!m.text.isEmpty())forge.tip(m.text,mx,y-44,8,W-8);
        }
        if(w>44){
            String name=s.file.name()==null?s.file.place:s.file.name(),how=(p.speed!=1?number(p.speed,2)+"x  ":"")+(p.view>0?VIEWS[p.view]+"  ":"")+(p.mute?"No sound":"");
            float left=Math.max(x,laneX)+14,room=x+w-left-12;
            if(room>20){Iron.text(Iron.fit(name,room,18,Iron.BOLD),left,y+22,18,Iron.BOLD,Iron.INK);Iron.text(Iron.fit(Clips.length(p.length())+"  "+how,room,15,Iron.THIN),left,y+44,15,Iron.THIN,Iron.SOFT);}
        }
        if(ghost>=0)return;
        hit("clip"+i,x,y,w,h,null).quiet().drag(new Drag(){
            float x0;boolean began,moving;
            @Override public void to(float mx,float my){
                if(!began){began=true;x0=mx;part=i;key=-1;pickA=pickB=-1;return;}
                if(!moving&&Math.abs(mx-x0)>10&&project().parts.size()>1){moving=true;film.play(false);ghostBy=x0-x;}
                if(moving){ghost=i;ghostX=mx;}
            }
            @Override public void end(){if(!moving&&began)seek(when(x0));}
        });
        if(w>30){edge(i,true,x-3,y,h);edge(i,false,x+w-11,y,h);}
    }
    /** An end of a clip. What was cut away can be pulled out again. */
    private void edge(int i,boolean start,float x,float y,float h){
        boolean hot=over(x,y,14,h)||held((start?"from":"to")+i);
        if(hot||i==part)Iron.fill(x+5,y+10,4,h-20,hot?Iron.LIT:Iron.MUTED);
        Project.Part p=project().parts.get(i);
        int ticks=film.sources.get(p.file).file.ticks;
        hit((start?"from":"to")+i,x,y,14,h,null).quiet().drag(new Drag(){
            float x0;double was;boolean began;double scale;
            @Override public void to(float mx,float my){
                if(!began){began=true;x0=mx;was=start?p.from:p.to;part=i;scale=p.speed/zoom;film.play(false);zoomed=true;return;}
                if(mx==x0&&was==(start?p.from:p.to))return;
                edit("edge"+i+start,()->{
                    double to=was+(mx-x0)*scale;
                    if(start)p.from=Math.max(0,Math.min(p.to-5,to));else p.to=Math.min(ticks,Math.max(p.from+5,to));
                });
                seek=start?project().start(i):project().start(i)+p.length()-.01;
            }
        });
    }

    // ---- over the editor

    private volatile List<Library.Item> picked;
    private void find(){
        Path root=root();
        Thread t=new Thread(()->{
            try{List<Library.Item> all=Library.all(root);all.removeIf(i->i.kind==Library.PROJECT||i.binned||i.damaged||i.modern!=Moment.sameVersion());picked=all;}
            catch(IOException|RuntimeException failure){picked=new ArrayList<>();}
        },"Gore clip list");
        t.setDaemon(true);t.start();
    }
    private void adding(){
        float w=760,h=720,x=(W-w)/2,y=(H-h)/2;
        Iron.window(x,y,w,h,22,0,0,0,0,0);
        Iron.text("Add a clip",x+30,y+42,28,Iron.BOLD,Iron.INK);
        ghost("shut","close","Close",x+w-66,y+18,48,24,Iron.MUTED,false,()->adding=false);
        List<Library.Item> all=picked;
        float top=open(picks,x+30,y+84,w-84,h-114,all==null?0:all.size()*56);
        for(int i=0;all!=null&&i<all.size();i++){
            Library.Item item=all.get(i);
            float ry=top+i*56;
            boolean hot=over(x+30,ry,w-84,50);
            if(seen(ry,50)){
                forge.shade("pick"+i,x+30,ry,w-84,50,12,hot,.7f);
                Iron.text(Iron.fit(item.title,w-420,20,Iron.BOLD),x+46,ry+25,20,Iron.BOLD,hot?Iron.LIT:Iron.INK);
                Iron.right(new java.text.SimpleDateFormat("d MMM yyyy, HH:mm").format(new java.util.Date(item.made))+"   "+Clips.length(item.ticks),x+w-70,ry+25,18,Iron.THIN,Iron.SOFT);
            }
            hit("pick"+i,x+30,ry,w-84,50,()->add(item));
        }
        shut(x+w-36);
        if(all==null)Iron.center("Loading",x,w,y+h/2,24,Iron.BOLD,Iron.MUTED);
        else if(all.isEmpty())Iron.center("No other clips yet",x,w,y+h/2,24,Iron.BOLD,Iron.MUTED);
    }
    private void add(Library.Item item){
        adding=false;
        say("Adding "+item.title+".");
        Thread t=new Thread(()->{
            try{
                Source old=film.sources.get(item.name),s=old!=null?old:Source.read(item.clip);
                Project more=of(root(),item.clip,s);
                minecraft.executeTask(()->{
                    if(Film.current()!=film)return;
                    film.sources.put(item.name,s);
                    edit(null,()->{project().parts.addAll(part+1,more.parts);part++;});
                });
            }catch(IOException|RuntimeException|OutOfMemoryError failure){minecraft.executeTask(()->say(failure instanceof OutOfMemoryError?"There is not enough memory for this clip.":"This clip cannot be read."));}
        },"Gore clip");
        t.setDaemon(true);t.start();
    }
    private void leaving(){
        float w=620,h=230,x=(W-w)/2,y=(H-h)/2;
        Iron.window(x,y,w,h,22,0,0,0,0,0);
        Iron.text("Keep what you made?",x+30,y+46,28,Iron.BOLD,Iron.INK);
        Iron.lines("Your clips stay as they are either way. A project keeps the cuts, the camera and the titles.",x+30,y+88,w-60,19,24,Iron.THIN,Iron.SOFT,2);
        float at=x+30;
        at+=word("keep","Save",at,y+h-78,50,true,()->{if(save())leave();})+12;
        at+=word("drop","Do not save",at,y+h-78,50,false,this::leave)+12;
        word("stay","Keep editing",at,y+h-78,50,false,()->leaving=false);
    }
}
