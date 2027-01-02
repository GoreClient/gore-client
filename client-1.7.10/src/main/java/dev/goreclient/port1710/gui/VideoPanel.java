package dev.goreclient.port1710.gui;

import dev.goreclient.port1710.clips.ClipFile;
import dev.goreclient.port1710.clips.Clips;
import dev.goreclient.port1710.clips.Export;
import dev.goreclient.port1710.clips.Library;
import dev.goreclient.port1710.clips.Moment;
import dev.goreclient.port1710.clips.Picker;
import dev.goreclient.port1710.clips.Project;
import gg.gore.menu.Iron;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;

/** What kind of video is made of a project, and how far it is. */
final class VideoPanel {
    private static final String[] SIZES={"720p","1080p","1440p","4K"},RATES={"30","60","120","240","480"},BLENDS={"Off","240","480","720","960"},AIMS={"Best","Discord"},
        SHAPES={"16:9","9:16","1:1","4:3"},QUALITY={"Small","Good","High","Master"},SHUTTER={"90","180","270","360"},VOICE={"96","128","160","192"},SPACING={"0.5 s","1 s","2 s","5 s"},FILES={"MP4","MOV","MKV"};
    private static final int[] TALL={720,1080,1440,2160},RATE={30,60,120,240,480},BLEND={0,240,480,720,960},VOICES={96_000,128_000,160_000,192_000};
    private static final double[] WIDE={16/9.0,9/16.0,1,4/3.0},MUCH={.35,1,2,4},GAPS={.5,1,2,5};
    /** How many bits a format needs for the same picture, beside H.264. */
    private static final double[] NEEDS={1,.65,.55,1,.7,1};
    private static final int SMALLEST=250_000,MUCHEST=300,SLOWEST=10,MOST=3840;
    private static final float LABEL=150;

    boolean open;
    private boolean more,chosenOnly;
    private Path made;
    private final ClipScreen s;
    private int size=1,rate=60,blend,aim,shape,format,quality=1,shutter=3,voice=3,spacing=2,holder,mbit;
    private boolean sound=true,deep,fine;
    private final StudioTextInput rateBox=number(n->rate=n),blendBox=number(n->blend=n),mbitBox=number(this::mbit),nameBox=new StudioTextInput(80,""),toolBox=new StudioTextInput(240,"Folder with ffmpeg.exe");

    VideoPanel(ClipScreen s){
        this.s=s;
        Map<String,String> was=Library.video(root());
        size=get(was,"size",1,3);rate=get(was,"rate",60,480);blend=get(was,"blend",0,MOST);aim=get(was,"aim",0,1);shape=get(was,"shape",0,3);
        format=get(was,"format",0,5);quality=get(was,"quality",1,3);shutter=get(was,"shutter",3,3);voice=get(was,"voice",3,3);spacing=get(was,"spacing",2,3);holder=get(was,"holder",0,2);mbit=get(was,"mbit",0,MUCHEST);
        sound=get(was,"sound",1,1)==1;deep=get(was,"deep",0,1)==1;fine=get(was,"fine",0,1)==1;
        nameBox.enter=()->s.type(null);
        toolBox.setText(Library.ffmpeg(root()));
        toolBox.enter=this::tool;
    }
    private static Path root(){return Moment.folder(net.minecraft.client.Minecraft.getInstance());}
    private static int get(Map<String,String> from,String key,int usual,int most){
        try{return Math.max(0,Math.min(most,Integer.parseInt(from.getOrDefault(key,""+usual))));}catch(NumberFormatException odd){return usual;}
    }
    private void keep(){
        Map<String,String> to=new HashMap<>();
        Object[] all={"size",size,"rate",rate,"blend",blend,"aim",aim,"shape",shape,"format",format,"quality",quality,"shutter",shutter,"voice",voice,"spacing",spacing,"holder",holder,"mbit",Math.min(mbit,MUCHEST),"sound",sound?1:0,"deep",deep?1:0,"fine",fine?1:0};
        for(int i=0;i<all.length;i+=2)to.put((String)all[i],""+all[i+1]);
        Library.video(root(),to);
    }
    /** Width for one of height. The editor shows the picture in this shape. */
    float shape(){return (float)WIDE[shape];}
    void show(){open=true;made=null;more=false;chosenOnly=s.stretch()!=null;}

    // ---- the plan

    private int format(){return aim==1||!Export.makes(format)?Export.H264:format;}
    private boolean deep(){return aim==0&&format()!=Export.H264&&(format()==Export.PRORES||deep&&Export.deep(format()));}
    private Export.Plan plan(){
        Export.Plan p=new Export.Plan();
        double[] only=chosenOnly?s.stretch():null;
        p.from=only==null?0:only[0];p.to=only==null?s.film().project().length():only[1];
        p.sound=sound;p.format=format();p.deep=deep();p.spacing=(float)GAPS[spacing];p.voice=VOICES[voice];p.shutter=(shutter+1)/4.0;p.fine=fine?2:1;
        double seconds=(p.to-p.from)/20;
        p.fps=fps();p.mix=mix(p.fps);
        int low;
        if(aim==1){
            // Small enough to send without Nitro: 10 MB, with a little room for the sound and the file itself.
            p.voice=Math.min(p.voice,128_000);
            double bits=9.3*8e6/seconds-(p.sound?p.voice+8_000:0);
            low=bits>5e6?1080:bits>1.8e6?720:480;
            p.bitrate=(int)Math.max(SMALLEST,Math.min(20e6,bits*.93));
        }else{
            low=TALL[size];
            p.bitrate=(int)Math.min(200e6,Math.max(SMALLEST,40e6*NEEDS[p.format]*MUCH[quality]*Math.pow(low/1080.0,1.6)*Math.sqrt(p.fps/60.0)));
            if(mbit>0)p.bitrate=Math.min(mbit,MUCHEST)*1_000_000;
        }
        p.height=even(WIDE[shape]<1?low/WIDE[shape]:low);p.width=even(p.height*WIDE[shape]);
        boolean alone=Export.alone(p.format,p.deep);
        if(aim==0&&p.format<=Export.AV1&&holder>0&&Export.ffmpeg()!=null){alone=false;p.end=holder==1?".mov":".mkv";}
        if(!alone)p.ffmpeg=Export.ffmpeg();
        return p;
    }
    private static int even(double v){return (int)Math.round(v/2)*2;}
    /** About how large the file gets. */
    private static double bytes(Export.Plan p){
        double seconds=p.frames()/(double)p.fps,dots=(double)p.width*p.height*p.fps;
        double video=p.format==Export.PRORES?dots*3.5:p.format==Export.FFV1?dots*(p.deep?7:4.5):p.bitrate;
        return seconds*(video+(p.sound?p.format==Export.PRORES?1_536_000:p.format==Export.FFV1?800_000:p.voice:0))/8;
    }
    /** How many pictures go into one: 720 recorded and 30 in the video are 24. */
    private int mix(int fps){return Math.max(1,Math.round(Math.min(blend,MOST)/(float)fps));}
    /** Windows' encoder takes about two billion pixels a second of video at most, so the largest sizes have a lower top rate. */
    private int top(){return aim==1?60:size==0?480:size==1?240:size==2?120:60;}
    private int fps(){return Math.max(SLOWEST,Math.min(top(),rate));}
    private static int at(int[] list,int value){for(int i=0;i<list.length;i++)if(list[i]==value)return i;return -1;}
    /** Only what was typed: the box also shows what a quality comes to. */
    private void mbit(int n){if(s.typing()==mbitBox)mbit=n;}
    private StudioTextInput number(IntConsumer set){
        StudioTextInput line=new StudioTextInput(4,"");
        line.changed=()->{
            String only=line.getText().replaceAll("[^0-9]","");
            if(!only.equals(line.getText()))line.setText(only);
            if(!only.isEmpty())set.accept(Integer.parseInt(only));
        };
        line.enter=()->s.type(null);
        return line;
    }
    /** Empty while you type a new number, with the old one behind it. Otherwise it shows what the video gets. */
    private void box(String key,StudioTextInput line,String now,float x,float y){
        if(s.typing()!=line){line.setText(now);line.setPlaceholder("");}
        else if(line.getText().equals(now)&&line.placeholder().isEmpty()){line.setPlaceholder(now);line.setText("");}
        s.field(key,line,x-96,y,96,42,null);
    }
    /** The name a video gets when you do not type one. */
    private String usual(Export.Plan p){
        String name=ClipFile.clean(s.title());
        return (name.isEmpty()?"Video":name)+" "+Math.min(p.width,p.height)+"p"+p.fps+(p.mix>1?" from "+p.fps*p.mix:"");
    }
    private void start(){
        if(aim==0&&format!=Export.H264&&!Export.checked()&&(!Export.makes(format)||deep&&!Export.deep(format))){s.say("One moment, Gore is still checking what this PC can make.");return;}
        Export.Plan p=plan();
        String own=ClipFile.clean(nameBox.getText());
        Path folder=folderNow();
        if(gone()){s.say("That folder is not there anymore. Choose another one under Save to.");return;}
        Path target=ClipFile.free(folder,own.isEmpty()?usual(p):own,p.end());
        made=null;s.type(null);keep();
        try{
            Export[] job=new Export[1];
            job[0]=new Export(s.film(),p,target,()->{
                open=true;
                if(job[0].finished()){made=target;nameBox.setText("");}else s.say(job[0].problem());
            });
            s.film().export=job[0];
        }catch(OutOfMemoryError failure){s.say("There is not enough memory for a video this large.");}
        catch(IOException failure){s.say("The video cannot be saved in "+folder);}
    }
    private static Path folderNow(){return ClipScreen.videos(net.minecraft.client.Minecraft.getInstance());}
    /** A folder you chose, for example on a drive that is not plugged in now. The usual one is simply made. */
    private static boolean gone(){return !Library.videos(root()).isEmpty()&&!java.nio.file.Files.isDirectory(folderNow());}
    private void choose(){
        s.type(null);
        net.minecraft.client.Minecraft game=net.minecraft.client.Minecraft.getInstance();
        Picker.folder("Where should your videos go?",folderNow(),path->game.executeTask(()->{
            if(!java.nio.file.Files.isWritable(path)){s.say("Gore may not save anything in that folder.");return;}
            Library.videos(root(),path.toString());
        }),problem->game.executeTask(()->s.say(problem)));
    }
    private void tool(){
        s.type(null);
        String where=toolBox.getText().trim().replace("\"","");
        Library.ffmpeg(root(),where);
        Export.look(where);
        s.say("Looking for FFmpeg there.");
    }
    private void folder(){
        Path video=made;
        Library.show(video,()->s.say(Files.isDirectory(video.getParent())?"It is in "+video.getParent():"That folder is not there anymore."));
    }

    // ---- drawing

    void paint(){
        float w=made!=null?620:820,h=made!=null?250:s.stretch()!=null&&!more?1020:960,x=(s.W-w)/2,y=Math.max(10,(s.H-h)/2);
        Iron.window(x,y,w,h,22,0,0,0,0,0);
        s.hit("panel",x,y,w,h,()->{}).quiet();
        float in=x+34,at=y+34,edge=x+w-34;
        if(made!=null){
            Iron.text("Your video is ready",in,at+6,28,Iron.BOLD,Iron.INK);
            Iron.lines(made.getFileName().toString(),in,at+48,w-68,19,24,Iron.THIN,Iron.SOFT,2);
            float bw=s.word("open","Open folder",in,y+h-80,50,true,this::folder)+12;
            bw+=s.word("again","Make another",in+bw,y+h-80,50,false,()->made=null)+12;
            s.word("done","Back to editing",in+bw,y+h-80,50,false,()->{made=null;open=false;});
            return;
        }
        Export.Plan p=plan();
        Iron.text("Make a video",in,at+6,28,Iron.BOLD,Iron.INK);
        s.ghost("shut","close","Close",x+w-66,y+14,48,24,Iron.MUTED,false,()->{open=false;s.type(null);keep();});
        s.chips("sheet",new String[]{"Video","Advanced"},more?1:0,in+230,at-14,42,20,15,i->{more=i==1;s.type(null);});
        at+=56;
        at=more?advanced(p,in,at,edge):basic(p,in,at,edge);
        double big=bytes(p)/1e6;
        String how=Clips.length(p.to-p.from)+" long, "+p.width+" x "+p.height+", about "+(big>=1000?String.format(java.util.Locale.ROOT,"%.1f GB",big/1000):Math.max(1,Math.round(big))+" MB");
        Iron.text(how,in,y+h-112,19,Iron.THIN,Iron.SOFT);
        String note=s.words();
        if(!note.isEmpty())Iron.lines(note,in,y+h-140,w-68,18,22,Iron.THIN,Iron.WARN,1);
        s.button("start","Start",in,y+h-86,w-68,56,23,true,this::start);
    }
    private static void name(String text,float x,float y){Iron.text(text,x,y+21,20,Iron.BOLD,Iron.MUTED);}
    private void row(String title,String group,String[] names,int chosen,float x,float y,IntConsumer set){name(title,x,y);s.chips(group,names,chosen,x+LABEL,y,42,20,15,i->{s.type(null);set.accept(i);});}
    private static void hint(String text,float x,float y){Iron.text(text,x+LABEL,y,17,Iron.THIN,Iron.SOFT);}

    /** The end of a path says the most, so the start is what goes. */
    private static String tail(String path,float room){
        if(Iron.width(path,19,Iron.THIN)<=room)return path;
        int from=0;
        while(from<path.length()&&Iron.width("..."+path.substring(from),19,Iron.THIN)>room)from++;
        return "..."+path.substring(from);
    }
    private float basic(Export.Plan p,float in,float at,float edge){
        nameBox.setPlaceholder(usual(p));
        name("Name",in,at);s.field("nameBox",nameBox,in+LABEL,at,edge-in-LABEL,42,null);at+=60;
        boolean gone=gone();
        name("Save to",in,at);
        Iron.text(tail(folderNow().toString(),edge-in-LABEL-130),in+LABEL,at+21,19,Iron.THIN,gone?Iron.WARN:Iron.SOFT);
        s.button("where","Change",edge-112,at,112,42,20,false,this::choose);at+=60;
        row("For","aim",AIMS,aim,in,at,i->aim=i);at+=60;
        if(s.stretch()!=null){row("Part","only",new String[]{"All of it","Chosen stretch"},chosenOnly?1:0,in,at,i->chosenOnly=i==1);at+=60;}
        row("Shape","shape",SHAPES,shape,in,at,i->shape=i);at+=60;
        if(aim==0){
            row("Size","size",SIZES,size,in,at,i->size=i);at+=60;
            row("Format","format",Export.FORMATS,format,in,at,i->format=i);at+=48;
            hint(!Export.checked()&&!Export.makes(format)?"One moment, checking whether this PC can make "+Export.FORMATS[format]:!Export.makes(format)?"This PC cannot make "+Export.FORMATS[format]+" without FFmpeg. It becomes H.264. See Advanced."
                :new String[]{"Plays everywhere","Half the size, newer players","Smallest, newest players","For editing programs, very large","For websites","Nothing is lost, very large"}[format],in,at+8);at+=36;
            if(p.format!=Export.PRORES&&p.format!=Export.FFV1){
                row("Quality","quality",QUALITY,mbit>0?-1:quality,in,at,i->{quality=i;mbit=0;});
                box("mbitBox",mbitBox,""+Math.max(1,Math.round(p.bitrate/1e6)),edge,at);at+=48;
                hint(s.typing()==mbitBox&&mbit>MUCHEST?"The most is "+MUCHEST+" Mbit/s":"The number is Mbit/s, type your own. More looks better and takes more space",in,at+8);at+=36;
            }
        }else{
            if(p.bitrate>SMALLEST)Iron.text("Fits in 10 MB, no Nitro needed. "+Math.min(p.width,p.height)+"p.",in,at+21,19,Iron.THIN,Iron.SOFT);
            else Iron.text("Too long for 10 MB. Cut it to under 4 minutes.",in,at+21,19,Iron.THIN,Iron.WARN);
            at+=60;
        }
        int can=0;
        while(can<RATE.length&&RATE[can]<=top())can++;
        row("Video FPS","rate",Arrays.copyOf(RATES,can),at(RATE,p.fps),in,at,i->rate=RATE[i]);
        box("rateBox",rateBox,""+p.fps,edge,at);at+=60;
        row("Blend from","blend",BLENDS,at(BLEND,blend),in,at,i->blend=BLEND[i]);
        box("blendBox",blendBox,blend==0?"Off":""+Math.min(blend,MOST),edge,at);at+=48;
        boolean asks=s.typing()==rateBox;
        hint(asks&&rate>top()?"The most is "+top()+" FPS "+(aim==1?"for Discord":"at "+SIZES[size]):asks&&rate<SLOWEST?"The least is "+SLOWEST+" FPS"
            :p.mix>1?"Records "+p.fps*p.mix+" FPS and blends every "+p.mix+" into one":blend>0?"Pick more than the video FPS to blend":"No blending, every picture is sharp",in,at+8);at+=36;
        row("Sound","sound",new String[]{"On","Off"},sound?0:1,in,at,i->sound=i==0);
        return at+60;
    }
    private float advanced(Export.Plan p,float in,float at,float edge){
        row("Colors","deep",new String[]{"8 bit","10 bit"},p.deep?1:0,in,at,i->{deep=i==1;if(deep&&Export.checked()&&!Export.deep(format()))s.say(format()==Export.H264?"10 bit needs another format than H.264.":"This PC cannot make 10 bit "+Export.FORMATS[format()]+".");});at+=48;
        hint("10 bit keeps skies and fades free of stripes",in,at+8);at+=40;
        row("Shutter","shutter",SHUTTER,shutter,in,at,i->shutter=i);at+=48;
        hint(p.mix>1?"How much of each picture's time is blended. 360 is the softest":"Only counts when you blend",in,at+8);at+=40;
        row("Extra sharp","fine",new String[]{"Off","On"},fine?1:0,in,at,i->fine=i==1);at+=48;
        hint("Draws twice as wide and high, then shrinks it. No rough edges, but slower",in,at+8);at+=40;
        row("Sound kbit/s","voice",VOICE,voice,in,at,i->voice=i);at+=60;
        row("Key pictures","spacing",SPACING,spacing,in,at,i->spacing=i);at+=48;
        hint("Closer together is easier to edit and jump in, but larger",in,at+8);at+=40;
        boolean has=Export.ffmpeg()!=null;
        if(has){row("File","holder",FILES,aim==0&&p.format<=Export.AV1?holder:-1,in,at,i->holder=i);at+=60;}
        name("FFmpeg",in,at);
        s.field("toolBox",toolBox,in+LABEL,at,edge-in-LABEL-112,42,null);
        s.button("tool","Look",edge-100,at,100,42,20,false,this::tool);at+=48;
        Iron.lines(has?"Found. ProRes, VP9 and FFV1 work, and so do MOV and MKV.":"Not found. It is a free program that makes ProRes, VP9 and FFV1. Everything else works without it.",in+LABEL,at+10,edge-in-LABEL,17,22,Iron.THIN,Iron.SOFT,2);
        return at+50;
    }

    void making(Export job){
        float w=900,x=(s.W-w)/2,shape=job.plan.width/(float)job.plan.height,ph=Math.min(s.H-420,w/shape),pw=ph*shape,y=(s.H-ph-250)/2;
        int picture=job.picture();
        Iron.fill(s.W/2-pw/2-2,y-2,pw+4,ph+4,0xff232328);
        if(picture!=0)Iron.image(picture,s.W/2-pw/2,y,pw,ph,0,1,1,0,false);
        y+=ph+44;
        Iron.center("Making your video",x,w,y,32,Iron.BOLD,Iron.INK);
        double part=job.progress();
        s.forge.slot("bar",x,y+34,w,26,9,true,false);
        Iron.fill(x+4,y+38,(float)((w-8)*part),18,Iron.ON);
        long left=job.left();
        Iron.center((int)(part*100)+"%"+(left<0?"":", about "+(left>=90?Math.round(left/60f)+" minutes":Math.max(1,left)+(left<2?" second":" seconds"))+" left"),x,w,y+82,21,Iron.THIN,Iron.SOFT);
        Iron.center(job.plan.width+" x "+job.plan.height+", "+(job.plan.mix>1?job.plan.fps*job.plan.mix+" FPS blended to ":"")+job.plan.fps+" FPS, "+Export.FORMATS[job.plan.format],x,w,y+110,19,Iron.THIN,Iron.MUTED);
        float bw=s.wide("Stop");
        s.word("stop","Stop",(s.W-bw)/2,y+136,50,false,()->job.cancel());
    }
}
