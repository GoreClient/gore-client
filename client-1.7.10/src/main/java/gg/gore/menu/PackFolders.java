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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/**
 * The resource packs of other clients on this PC, at the places those clients use by themselves. Their folders are only
 * read. A pack that is wanted gets copied into Gore's own folder.
 */
public final class PackFolders {
    private static final int PICTURE=64,MOST=2000,DEEP=4;
    private static final long BIGGEST=2L<<30;
    /** Another client, or a folder of packs inside one. Everything here is filled in by {@link #look} before anybody else sees it. */
    public static final class Client {
        public final String name;
        /** Its folders that exist, the most likely one first. */
        public final List<File> folders=new ArrayList<>();
        /** Folders with packs in them. */
        public final List<Client> inside=new ArrayList<>();
        public final List<Pack> packs=new ArrayList<>();
        /** Packs that only fit a newer Minecraft. */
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
    private PackFolders(){}

    /** Slow: not on the game's thread. */
    public static List<Client> look(){
        // 1.7.10 runs with a home of its own. The launcher tells where the real one is.
        String real=System.getenv("GORE_F2_HOST_ROAMING");
        if(real!=null&&real.toLowerCase(java.util.Locale.ROOT).replace('/','\\').endsWith("\\appdata\\roaming")){
            File roaming=new File(real);
            return look(roaming,roaming.getParentFile().getParentFile());
        }
        String roaming=System.getenv("APPDATA"),home=System.getenv("USERPROFILE");
        if(home==null)home=System.getProperty("user.home",".");
        return look(roaming!=null?new File(roaming):new File(home,"AppData/Roaming"),new File(home));
    }
    static List<Client> look(File roaming,File home){
        File minecraft=new File(roaming,".minecraft/resourcepacks");
        List<Client> all=new ArrayList<>();
        add(all,"Minecraft",minecraft);
        List<File> one=new ArrayList<>();
        for(File app:children(new File(roaming,"Polyfrost"))){
            one.add(new File(app,".minecraft/resourcepacks"));
            for(File cluster:children(new File(app,"clusters")))one.add(new File(cluster,"resourcepacks"));
        }
        add(all,"OneClient",one.toArray(new File[0]));
        // These three play from Minecraft's own folder unless told otherwise. Lunar has one folder for each profile too.
        File lunar=new File(home,".lunarclient");
        if(lunar.isDirectory()){
            List<File> places=new ArrayList<>();
            places.add(minecraft);
            for(File profile:children(new File(lunar,"profiles"))){
                places.add(new File(profile,"resourcepacks"));
                for(File version:children(profile))places.add(new File(version,"resourcepacks"));
            }
            add(all,"Lunar",places.toArray(new File[0]));
        }
        if(new File(roaming,"Badlion Client").isDirectory())add(all,"Badlion",minecraft);
        if(new File(roaming,".feather").isDirectory()||new File(home,".feather").isDirectory()
            ||new File(roaming,".minecraft/feather").isDirectory())add(all,"Feather",minecraft);
        add(all,"Modrinth",each(new File(roaming,"ModrinthApp/profiles"),"resourcepacks"));
        add(all,"Prism",each(new File(roaming,"PrismLauncher/instances"),".minecraft/resourcepacks","minecraft/resourcepacks"));
        add(all,"CurseForge",each(new File(home,"curseforge/minecraft/Instances"),"resourcepacks"));
        return all;
    }
    private static File[] each(File parent,String... inside){
        List<File> found=new ArrayList<>();
        for(File one:children(parent))for(String name:inside)found.add(new File(one,name));
        return found.toArray(new File[0]);
    }
    private static List<File> children(File folder){
        List<File> all=new ArrayList<>();
        File[] here=folder.listFiles();
        if(here!=null)for(File one:here)if(one.isDirectory())all.add(one);
        all.sort(Comparator.comparing(File::getName));
        return all;
    }
    private static void add(List<Client> all,String name,File... places){
        Client client=new Client(name,null);
        int most=-1;
        int[] left={MOST};
        for(File place:places){
            if(!place.isDirectory())continue;
            int before=client.all();
            read(client,place,0,left);
            // The folder that opens is the one with the most packs for this game.
            int fit=client.all()-before;
            if(fit>most){most=fit;client.folders.add(0,place);}else client.folders.add(place);
        }
        if(client.folders.isEmpty())return;
        tidy(client);
        all.add(client);
    }
    private static void read(Client into,File place,int depth,int[] left){
        File[] here=place.listFiles();
        if(here==null)return;
        for(File file:here){
            if(left[0]--<=0)return;
            boolean folder=file.isDirectory();
            if(folder&&!new File(file,"pack.mcmeta").isFile()){
                // Packs sorted into folders. Links could lead anywhere, or back here.
                if(depth>=DEEP||Files.isSymbolicLink(file.toPath()))continue;
                Client sub=null;
                for(Client one:into.inside)if(one.name.equalsIgnoreCase(file.getName()))sub=one;
                boolean fresh=sub==null;
                if(fresh)sub=new Client(file.getName(),into);
                read(sub,file,depth+1,left);
                sub.folders.add(file);
                if(fresh&&(sub.newer>0||!sub.packs.isEmpty()||!sub.inside.isEmpty()))into.inside.add(sub);
                continue;
            }
            if(!folder&&!file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".zip"))continue;
            Pack pack=new Pack(file,folder);
            int format;
            try{format=read(pack,folder);}
            catch(IOException|RuntimeException notAPack){continue;}
            if(format!=1){if(format>1)into.newer++;continue;}
            boolean known=false;
            for(Pack one:into.packs)known|=one.name.equalsIgnoreCase(pack.name);
            if(!known)into.packs.add(pack);
        }
    }
    private static void tidy(Client client){
        for(int i=client.inside.size();i-->0;){
            Client sub=client.inside.get(i);
            tidy(sub);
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

    /** The number of the pack format: 1 is for 1.6 to 1.8.9. 0: no pack. */
    private static int read(Pack pack,boolean folder)throws IOException{
        byte[] about,picture;
        if(folder){
            about=small(new File(pack.file,"pack.mcmeta"));
            picture=small(new File(pack.file,"pack.png"));
        }else try(ZipFile zip=new ZipFile(pack.file)){
            about=small(zip,"pack.mcmeta");
            picture=small(zip,"pack.png");
        }
        if(about==null)return 0;
        String text=new String(about,StandardCharsets.UTF_8);
        java.util.regex.Matcher number=java.util.regex.Pattern.compile("\"pack_format\"\\s*:\\s*\"?(\\d{1,4})").matcher(text);
        int format=number.find()?Integer.parseInt(number.group(1)):0;
        if(format!=1)return format;
        java.util.regex.Matcher words=java.util.regex.Pattern.compile("\"description\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.){0,400})\"").matcher(text);
        if(words.find())pack.help=plain(words.group(1));
        if(picture!=null)try{pack.picture=shrink(ImageIO.read(new ByteArrayInputStream(picture)));}
        catch(IOException|RuntimeException broken){/* a pack without a usable picture */}
        return format;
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
