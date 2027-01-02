package gg.gore.menu;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/**
 * The resource packs of other clients on this PC, at the places those clients use by themselves. Their folders are only
 * read. A pack that is wanted gets copied into Gore's own folder.
 *
 * Every pack is read once, a few at a time, and what was read is kept in config/gore-pack-index.gz until the file changes.
 */
public final class PackFolders {
    public static final boolean MAC=System.getProperty("os.name","").startsWith("Mac");
    private static final int PICTURE=64,MOST=2000,DEEP=4,INDEX=0x47504932;
    /** What a pack is to this game: made for it, made for another version but usable, little of it usable, of no use. 0 is no pack. */
    private static final int FITS=1,OTHER=2,LITTLE=3,NEWER=4;
    /** Whose folder it is: this game's, nobody's in particular, a game as old as this one, a newer game. */
    private static final int OURS=0,ANY=1,OLD=2,NEW=3;
    private static final long BIGGEST=2L<<30;
    /** Another client, or a folder of packs inside one. Everything here is filled in by {@link #look} before anybody else sees it. */
    public static final class Client {
        public final String name;
        /** Its folders that exist. Those of newer versions of the game come last. */
        public final List<File> folders=new ArrayList<>();
        private File best;
        /** The folder to show to the player. Null if there are only folders for other versions. */
        public File opens(){return parent==null?best:folders.isEmpty()?null:folders.get(0);}
        /** Folders with packs in them. */
        public final List<Client> inside=new ArrayList<>();
        public final List<Pack> packs=new ArrayList<>();
        /** Packs that only a newer Minecraft can use. */
        public int newer;
        /** Null for a client. */
        public final Client parent;
        Client(String name,Client parent){this.name=name;this.parent=parent;}
        /** Packs in here and in the folders inside. */
        public int all(){int n=packs.size();for(Client one:inside)n+=one.all();return n;}
        public int allNewer(){int n=newer;for(Client one:inside)n+=one.allNewer();return n;}
    }
    public static final class Pack {
        public final File file;
        /** The name it gets in Gore's folder. A folder becomes a zip, so both versions of the game can share it. */
        public final String name;
        public String help="";
        /** RGBA, 64 x 64, or null. */
        public byte[] picture;
        Pack(File file,boolean folder){this.file=file;name=folder?file.getName()+".zip":file.getName();}
    }
    /** What one file said about itself. */
    private static final class Known {
        final long time,size;
        final int kind;
        final String help;
        final byte[] picture;
        Known(long time,long size,int kind,String help,byte[] picture){this.time=time;this.size=size;this.kind=kind;this.help=help;this.picture=picture;}
    }
    /** A pack that is being read. */
    private static final class Wait {
        final Client into;final Pack pack;final Future<Known> answer;
        Wait(Client into,Pack pack,Future<Known> answer){this.into=into;this.pack=pack;this.answer=answer;}
    }
    private static final Map<String,Known> KNOWN=new ConcurrentHashMap<>();
    private static final java.util.Set<String> USED=ConcurrentHashMap.newKeySet();
    private static ExecutorService readers;
    private static volatile List<Client> found=new ArrayList<>();
    private static volatile Client own;
    private static volatile boolean looking,looked;
    private static boolean loaded;
    private static volatile boolean fresh;
    private PackFolders(){}

    /**
     * Looks again in the background. What was found before stays until then. The folder is Gore's own, the number is
     * the middle one of this game's version: 8 for 1.8.9, 7 for 1.7.10.
     */
    public static synchronized void start(File mine,int game){
        if(looking)return;
        looking=true;
        Thread search=new Thread(()->{
            try{
                File index=new File("config/gore-pack-index.gz");
                if(!loaded){loaded=true;load(index);}
                USED.clear();fresh=false;
                Client here=new Client("",null);
                fill(here,game,mine);
                own=here;
                List<Client> all=look(game,looked?part->{}:part->found=part);
                found=all;looked=true;
                boolean gone=KNOWN.keySet().retainAll(USED);
                if(fresh||gone)save(index);
            }catch(RuntimeException wrong){looked=true;
            }finally{looking=false;}
        },"Gore pack folders");
        search.setDaemon(true);search.start();
    }
    /** The other clients found so far. */
    public static List<Client> clients(){return found;}
    /** True until every client was looked at once. */
    public static boolean waiting(){return !looked;}
    /** The folders inside Gore's own pack folder, or null before they were read. */
    public static Client own(){return own;}
    /** The names of the folders in Gore's own pack folder that are not packs themselves. Quick. */
    public static List<String> sorted(File mine){
        List<String> names=new ArrayList<>();
        for(File one:children(mine))if(!new File(one,"pack.mcmeta").isFile())names.add(one.getName());
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }
    /** One of them, or null before it was read. */
    public static Client mine(String name){
        Client here=own;
        if(here==null)return null;
        for(Client one:here.inside)if(one.name.equals(name))return one;
        return looking?null:new Client(name,here);
    }
    /** "12 packs, 2 folders" */
    public static String holds(Client one){
        int n=one.all(),folders=one.inside.size();
        String packs=n==0&&one.allNewer()>0?"Only packs for newer versions":n==1?"1 pack":n+" packs";
        return folders==0?packs:packs+", "+(folders==1?"1 folder":folders+" folders");
    }

    private static List<Client> look(int game,Consumer<List<Client>> part){
        // 1.7.10 runs with a home of its own. The launcher tells where the real one is.
        String real=System.getenv("GORE_F2_HOST_ROAMING"),system=System.getProperty("os.name","");
        if(real!=null&&real.toLowerCase(java.util.Locale.ROOT).replace('/','\\').endsWith("\\appdata\\roaming"))
            return look(system,new File(real).getParentFile().getParentFile(),real,game,part);
        String home=system.startsWith("Windows")?System.getenv("USERPROFILE"):null;
        if(home==null)home=System.getProperty("user.home",".");
        return look(system,new File(home),System.getenv(system.startsWith("Windows")?"APPDATA":"XDG_DATA_HOME"),game,part);
    }
    /** Where programs keep their things is another folder on every system. It can be given, or null for the usual one. */
    static List<Client> look(String system,File home,String given,int game,Consumer<List<Client>> part){
        File data,minecraft;
        if(system.startsWith("Windows")){
            data=given!=null?new File(given):new File(home,"AppData/Roaming");
            minecraft=new File(data,".minecraft");
        }else if(system.startsWith("Mac")){
            data=new File(home,"Library/Application Support");
            minecraft=new File(data,"minecraft"); // no dot on a Mac
        }else{
            data=given!=null&&given.startsWith("/")?new File(given):new File(home,".local/share");
            minecraft=new File(home,".minecraft");
        }
        // Flatpak on Linux gives every program a home of its own.
        File apps=new File(home,".var/app");
        File packs=new File(minecraft,"resourcepacks");
        List<Client> all=new ArrayList<Client>(){
            @Override public boolean add(Client one){super.add(one);part.accept(new ArrayList<>(this));return true;}
        };
        add(all,"Minecraft",game,packs,new File(apps,"com.mojang.Minecraft/.minecraft/resourcepacks"));
        List<File> one=new ArrayList<>();
        for(File app:children(new File(data,"Polyfrost"))){
            one.add(new File(app,".minecraft/resourcepacks"));
            for(File cluster:children(new File(app,"clusters")))one.add(new File(cluster,"resourcepacks"));
        }
        add(all,"OneClient",game,one.toArray(new File[0]));
        // These three play from Minecraft's own folder unless told otherwise. A profile of Lunar can have a folder of its own too.
        List<File> moon=new ArrayList<>();
        lunar(moon,new File(home,".lunarclient"),packs);
        File sandbox=new File(apps,"com.lunarclient.LunarClient");
        lunar(moon,new File(sandbox,".lunarclient"),new File(sandbox,".minecraft/resourcepacks"));
        add(all,"Lunar",game,moon.toArray(new File[0]));
        if(new File(data,"Badlion Client").isDirectory()||new File(home,".config/Badlion Client").isDirectory())add(all,"Badlion",game,packs);
        if(new File(data,".feather").isDirectory()||new File(home,".feather").isDirectory()
            ||new File(minecraft,"feather").isDirectory())add(all,"Feather",game,packs);
        add(all,"Modrinth",game,each("resourcepacks",new File(data,"ModrinthApp/profiles"),
            new File(apps,"com.modrinth.ModrinthApp/data/ModrinthApp/profiles")));
        List<File> prism=new ArrayList<>();
        for(String inside:new String[]{".minecraft/resourcepacks","minecraft/resourcepacks"})
            java.util.Collections.addAll(prism,each(inside,new File(data,"PrismLauncher/instances"),
                new File(apps,"org.prismlauncher.PrismLauncher/data/PrismLauncher/instances")));
        add(all,"Prism",game,prism.toArray(new File[0]));
        List<File> curse=new ArrayList<>();
        curse.add(new File(home,"curseforge/minecraft/Instances"));
        // A Mac asks the player before a program may look into Documents. Only worth it if CurseForge is there.
        if(new File(data,"CurseForge").isDirectory())curse.add(new File(home,"Documents/curseforge/minecraft/Instances"));
        add(all,"CurseForge",game,each("resourcepacks",curse.toArray(new File[0])));
        return all;
    }
    /** Lunar sorts some profiles by version (profiles/lunar/1.8), others lie right in profiles. Either can have a game folder inside. */
    private static void lunar(List<File> places,File lunar,File packs){
        if(!lunar.isDirectory())return;
        places.add(packs);
        for(File profile:children(new File(lunar,"profiles"))){
            List<File> games=children(profile);
            games.add(0,profile);
            for(File one:games){
                places.add(new File(one,"resourcepacks"));
                places.add(new File(one,".minecraft/resourcepacks"));
            }
        }
    }
    /** Whose packs a folder is for, told by the folders it lies in: "1.8", "1.21.4", "1.21 Fabric", "26.2". */
    private static int whose(File place,int game){
        File in=place.getParentFile();
        for(int i=0;i<3&&in!=null;i++,in=in.getParentFile()){
            java.util.regex.Matcher version=VERSION.matcher(in.getName());
            if(!version.matches())continue;
            if(version.group(1)==null)return NEW;
            int middle=Integer.parseInt(version.group(1));
            if(middle==game)return OURS;
            if(middle>8)return NEW;
            if(middle>=6)return OLD;
        }
        return ANY;
    }
    private static final java.util.regex.Pattern VERSION=java.util.regex.Pattern.compile("(?:1\\.(\\d{1,2})|2\\d\\.\\d{1,2})(?:\\.\\d+)*(?:[ _+-].*)?");
    /** Opens a folder in the program for files. Java's own way does not work in a game on a Mac. */
    public static void open(File folder)throws IOException{
        String system=System.getProperty("os.name","");
        if(system.startsWith("Windows")){java.awt.Desktop.getDesktop().open(folder);return;}
        if(!folder.isDirectory())throw new IOException("gone");
        new ProcessBuilder(system.startsWith("Mac")?"/usr/bin/open":"xdg-open",folder.getAbsolutePath())
            .redirectErrorStream(true).redirectOutput(new File("/dev/null")).start();
    }
    private static File[] each(String inside,File... parents){
        List<File> found=new ArrayList<>();
        for(File parent:parents)for(File one:children(parent))found.add(new File(one,inside));
        return found.toArray(new File[0]);
    }
    private static List<File> children(File folder){
        List<File> all=new ArrayList<>();
        File[] here=folder.listFiles();
        if(here!=null)for(File one:here)if(one.isDirectory())all.add(one);
        all.sort(Comparator.comparing(File::getName));
        return all;
    }
    private static void add(List<Client> all,String name,int game,File... places){
        Client client=new Client(name,null);
        fill(client,game,places);
        if(!client.folders.isEmpty())all.add(client);
    }
    private static void fill(Client client,int game,File... places){
        int most=-1;
        int[] left={MOST};
        List<File> order=new ArrayList<>();
        java.util.Set<Path> seen=new java.util.HashSet<>();
        for(File place:places)try{
            // Two places can be the same folder, through a link.
            if(place.isDirectory()&&seen.add(place.toPath().toRealPath()))order.add(place);
        }catch(IOException|RuntimeException closed){/* nothing to read there */}
        // Folders of newer versions last: a pack that is in two places is taken from the better one.
        order.sort(Comparator.comparingInt(place->whose(place,game)));
        for(File place:order){
            client.folders.add(place);
            int fit=0,newer=0,whose=whose(place,game);
            List<Wait> waiting=new ArrayList<>();
            list(client,place.toPath(),0,left,waiting);
            Map<Client,java.util.Set<String>> names=new HashMap<>();
            for(Wait one:waiting){
                Known known;
                try{known=one.answer.get();}catch(Exception broken){continue;}
                if(known.kind==0)continue;
                if(known.kind==FITS)fit++;else if(known.kind!=OTHER)newer++;
                if(known.kind==NEWER){one.into.newer++;continue;}
                java.util.Set<String> taken=names.computeIfAbsent(one.into,c->{
                    java.util.Set<String> now=new java.util.HashSet<>();
                    for(Pack p:c.packs)now.add(p.name.toLowerCase(java.util.Locale.ROOT));
                    return now;
                });
                if(!taken.add(one.pack.name.toLowerCase(java.util.Locale.ROOT)))continue;
                one.pack.help=known.kind==OTHER?"Made for another version, it may look wrong"
                    :known.kind==LITTLE?"Made for a newer version, little of it shows here":known.help;
                one.pack.picture=known.picture;
                one.into.packs.add(one.pack);
            }
            // The folder that opens: never one with packs for newer versions only. This game's own first, then the most packs.
            if(whose==NEW||whose!=OURS&&fit==0&&newer>0)continue;
            int worth=fit==0?whose==OURS?1:0:fit+(whose==OURS?2*MOST:MOST);
            if(worth>most){most=worth;client.best=place;}
        }
        tidy(client);
    }
    private static void list(Client into,Path place,int depth,int[] left,List<Wait> waiting){
        List<Path> here=new ArrayList<>();
        try(java.nio.file.DirectoryStream<Path> all=Files.newDirectoryStream(place)){for(Path one:all)here.add(one);}
        catch(IOException|java.nio.file.DirectoryIteratorException|SecurityException closed){return;}
        for(Path path:here){
            if(left[0]--<=0)return;
            BasicFileAttributes about;
            try{about=Files.readAttributes(path,BasicFileAttributes.class);}catch(IOException|SecurityException gone){continue;}
            File file=path.toFile();
            boolean folder=about.isDirectory();
            if(folder){
                try{about=Files.readAttributes(path.resolve("pack.mcmeta"),BasicFileAttributes.class);}
                catch(IOException|SecurityException notAPack){
                    // Packs sorted into folders. Links could lead anywhere, or back here.
                    if(depth>=DEEP||Files.isSymbolicLink(path))continue;
                    Client sub=null;
                    for(Client one:into.inside)if(one.name.equalsIgnoreCase(file.getName()))sub=one;
                    if(sub==null)into.inside.add(sub=new Client(file.getName(),into));
                    sub.folders.add(file);
                    list(sub,path,depth+1,left,waiting);
                    continue;
                }
            }else if(!file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".zip"))continue;
            waiting.add(new Wait(into,new Pack(file,folder),known(file,folder,about.lastModifiedTime().toMillis(),about.size())));
        }
    }
    private static Future<Known> known(File file,boolean folder,long time,long size){
        String key=file.getPath();
        USED.add(key);
        Known before=KNOWN.get(key);
        if(before!=null&&before.time==time&&before.size==size)return java.util.concurrent.CompletableFuture.completedFuture(before);
        synchronized(PackFolders.class){
            if(readers==null)readers=Executors.newFixedThreadPool(Math.max(2,Math.min(4,Runtime.getRuntime().availableProcessors()-1)),work->{
                Thread one=new Thread(work,"Gore pack reader");one.setDaemon(true);one.setPriority(Thread.NORM_PRIORITY-1);return one;
            });
        }
        return readers.submit(()->{
            Known now;
            try{now=read(file,folder,time,size);}
            catch(IOException|RuntimeException notAPack){now=new Known(time,size,0,"",null);}
            KNOWN.put(key,now);fresh=true;
            return now;
        });
    }
    private static void load(File index){
        if(!index.isFile())return;
        try(java.io.DataInputStream in=new java.io.DataInputStream(new java.io.BufferedInputStream(new java.util.zip.GZIPInputStream(Files.newInputStream(index.toPath())),1<<16))){
            if(in.readInt()!=INDEX)return;
            for(int n=Math.min(in.readInt(),20_000);n-->0;){
                String key=in.readUTF();
                long time=in.readLong(),size=in.readLong();
                int kind=in.readInt();
                String help=in.readUTF();
                byte[] picture=null;
                if(in.readBoolean())in.readFully(picture=new byte[PICTURE*PICTURE*4]);
                KNOWN.put(key,new Known(time,size,kind,help,picture));
            }
        }catch(IOException|RuntimeException broken){/* it is only there to save time */}
    }
    private static void save(File index){
        Path half=null;
        try{
            Files.createDirectories(index.toPath().getParent());
            half=Files.createTempFile(index.toPath().getParent(),"gore-pack-index",".part");
            Map<String,Known> all=new HashMap<>(KNOWN);
            try(java.io.DataOutputStream out=new java.io.DataOutputStream(new java.io.BufferedOutputStream(new java.util.zip.GZIPOutputStream(Files.newOutputStream(half)),1<<16))){
                out.writeInt(INDEX);out.writeInt(all.size());
                for(Map.Entry<String,Known> one:all.entrySet()){
                    Known k=one.getValue();
                    out.writeUTF(one.getKey());out.writeLong(k.time);out.writeLong(k.size);out.writeInt(k.kind);out.writeUTF(k.help);
                    out.writeBoolean(k.picture!=null);
                    if(k.picture!=null)out.write(k.picture);
                }
            }
            Files.move(half,index.toPath(),StandardCopyOption.REPLACE_EXISTING);
        }catch(IOException|RuntimeException wrong){
            if(half!=null)try{Files.deleteIfExists(half);}catch(IOException stays){/* a few unused bytes */}
        }
    }
    private static void tidy(Client client){
        for(int i=client.inside.size();i-->0;){
            Client sub=client.inside.get(i);
            tidy(sub);
            if(sub.packs.isEmpty()&&sub.inside.isEmpty()&&sub.newer==0){client.inside.remove(i);continue;}
            // An unpacked zip often is a folder with nothing but the real pack folder in it.
            if(sub.inside.isEmpty()&&sub.newer==0&&sub.packs.size()==1&&sub.packs.get(0).file.isDirectory()){
                client.inside.remove(i);
                Pack only=sub.packs.get(0);
                boolean known=false;
                for(Pack one:client.packs)known|=one.name.equalsIgnoreCase(only.name);
                if(!known)client.packs.add(only);
            }
        }
        client.inside.sort(Comparator.comparing(c->c.name,String.CASE_INSENSITIVE_ORDER));
        client.packs.sort(Comparator.comparing(p->p.name,String.CASE_INSENSITIVE_ORDER));
    }

    private static Known read(File file,boolean folder,long time,long size)throws IOException{
        byte[] about,picture=null;
        int names=0;
        if(folder){
            about=small(new File(file,"pack.mcmeta"));
            picture=small(new File(file,"pack.png"));
            for(String one:BEFORE)if(new File(file,one).isDirectory())names|=1;
            for(String one:SINCE)if(new File(file,one).isDirectory())names|=2;
        }else try(ZipFile zip=new ZipFile(file)){
            about=small(zip,"pack.mcmeta");
            picture=small(zip,"pack.png");
            // Only the list of names, which is in memory already. Packs for this game are done after a few.
            if(about!=null)for(java.util.Enumeration<? extends ZipEntry> all=zip.entries();(names&1)==0&&all.hasMoreElements();){
                String name=all.nextElement().getName();
                for(String one:BEFORE)if(name.startsWith(one))names|=1;
                for(String one:SINCE)if(name.startsWith(one))names|=2;
            }
        }
        if(about==null)return new Known(time,size,0,"",null);
        String text=new String(about,StandardCharsets.UTF_8);
        int kind=kind(text,(names&1)!=0,(names&2)!=0);
        if(kind==0||kind==NEWER)return new Known(time,size,kind,"",null);
        java.util.regex.Matcher words=java.util.regex.Pattern.compile("\"description\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.){0,400})\"").matcher(text);
        String help=words.find()?plain(words.group(1)):"";
        byte[] small=null;
        if(picture!=null)try{small=shrink(ImageIO.read(new ByteArrayInputStream(picture)));}
        catch(IOException|RuntimeException broken){/* a pack without a usable picture */}
        return new Known(time,size,kind,help,small);
    }
    /** Where the pictures of blocks and items were up to 1.12, and folders that only newer versions know. */
    private static final String[] BEFORE={"assets/minecraft/textures/blocks/","assets/minecraft/textures/items/"},
        SINCE={"assets/minecraft/textures/block/","assets/minecraft/textures/item/","assets/minecraft/textures/gui/sprites/",
            "assets/minecraft/items/","assets/minecraft/atlases/","assets/minecraft/shaders/core/"};
    /**
     * The number in a pack is 1 for 1.6 to 1.8.9, but many packs carry a wrong one. So a pack is only left out if its number
     * is another one and its files are for a newer game too. Without a number this game cannot load it at all.
     */
    private static int kind(String text,boolean before,boolean since){
        java.util.regex.Matcher number=java.util.regex.Pattern.compile("\"pack_format\"\\s*:\\s*\"?(\\d{1,4})").matcher(text);
        int format=number.find()?Integer.parseInt(number.group(1)):0;
        if(format==0)return text.contains("\"min_format\"")?NEWER:0;
        if(format==1)return since&&!before?LITTLE:FITS;
        return since&&!before?NEWER:OTHER;
    }
    /** Text from JSON, without colours and line breaks. */
    static String plain(String json){
        StringBuilder s=new StringBuilder();
        for(int i=0;i<json.length();i++){
            char c=json.charAt(i);
            if(c=='\\'&&i+1<json.length()){
                c=json.charAt(++i);
                if(c=='u'&&i+4<json.length()&&json.substring(i+1,i+5).matches("[0-9a-fA-F]{4}")){
                    c=(char)Integer.parseInt(json.substring(i+1,i+5),16);i+=4;
                }else if(c=='n'||c=='r'||c=='t')c=' ';
            }
            if(c=='\u00a7'){
                // The letter after it may be written as an escape too, but nobody does that.
                i++;continue;
            }
            s.append(c<' '?' ':c);
        }
        return s.toString().trim();
    }
    private static byte[] small(File file)throws IOException{
        if(!file.isFile()||file.length()>8<<20)return null;
        return Files.readAllBytes(file.toPath());
    }
    private static byte[] small(ZipFile zip,String name)throws IOException{
        ZipEntry entry=zip.getEntry(name);
        if(entry==null)return null;
        try(InputStream in=zip.getInputStream(entry)){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] part=new byte[16384];
            for(int n;(n=in.read(part))>0;){out.write(part,0,n);if(out.size()>8<<20)return null;}
            return out.toByteArray();
        }
    }
    private static byte[] shrink(BufferedImage from){
        if(from==null)return null;
        BufferedImage small=new BufferedImage(PICTURE,PICTURE,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=small.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,from.getWidth()<=PICTURE
            ?RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR:RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(from,0,0,PICTURE,PICTURE,null);
        g.dispose();
        int[] argb=small.getRGB(0,0,PICTURE,PICTURE,null,0,PICTURE);
        byte[] rgba=new byte[argb.length*4];
        for(int i=0;i<argb.length;i++){
            rgba[i*4]=(byte)(argb[i]>>16);rgba[i*4+1]=(byte)(argb[i]>>8);rgba[i*4+2]=(byte)argb[i];rgba[i*4+3]=(byte)(argb[i]>>24);
        }
        return rgba;
    }

    /** Copies a pack into Gore's folder. Never replaces a file there. Slow: not on the game's thread. */
    public static void copy(Pack pack,File into)throws IOException{
        Path to=into.toPath().resolve(pack.name);
        if(!to.getParent().equals(into.toPath()))throw new IOException("name");
        Files.createDirectories(into.toPath());
        if(Files.exists(to,LinkOption.NOFOLLOW_LINKS))return;
        // Not a .zip until it is complete, so the game cannot find half a pack.
        Path half=Files.createTempFile(into.toPath(),"copy-",".part");
        try{
            if(pack.file.isDirectory())zip(pack.file.toPath(),half);
            else{
                if(pack.file.length()>BIGGEST)throw new IOException("size");
                Files.copy(pack.file.toPath(),half,StandardCopyOption.REPLACE_EXISTING);
            }
            Files.move(half,to);
        }finally{Files.deleteIfExists(half);}
    }
    private static void zip(Path folder,Path to)throws IOException{
        List<Path> files=new ArrayList<>();
        // Links are not followed.
        try(Stream<Path> all=Files.walk(folder)){all.filter(p->Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)).forEach(files::add);}
        catch(java.io.UncheckedIOException wrong){throw wrong.getCause();}
        long size=0;
        for(Path file:files)size+=Files.size(file);
        if(size>BIGGEST||files.size()>200_000)throw new IOException("size");
        try(OutputStream out=Files.newOutputStream(to);ZipOutputStream zip=new ZipOutputStream(new java.io.BufferedOutputStream(out,1<<16))){
            for(Path file:files){
                zip.putNextEntry(new ZipEntry(folder.relativize(file).toString().replace('\\','/')));
                Files.copy(file,zip);
                zip.closeEntry();
            }
        }
    }
}
