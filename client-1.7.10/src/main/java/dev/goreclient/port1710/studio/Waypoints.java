package dev.goreclient.port1710.studio;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.Minecraft;

public final class Waypoints {
    public static final class Point {
        public final String scope,name;
        public final int x,y,z,color;
        Point(String scope,String name,int x,int y,int z,int color){
            this.scope=scope;this.name=name;this.x=x;this.y=y;this.z=z;this.color=color;
        }
    }
    static final int LIMIT=256;
    private static final int MAX_BYTES=65536;
    private static Path target(){return dev.goreclient.port1710.guard.PortFolders.config("waypoints.tsv");}
    private static final List<Point> points=new ArrayList<>();
    private static final Point[] EMPTY=new Point[0];
    private static String scope="",source;
    private static boolean local,readOnly;
    private static int dimension;
    private static Point[] current=EMPTY;

    public static void load(){
        Path FILE=target();
        if(Files.notExists(FILE))return;
        try{
            if(!Files.isRegularFile(FILE)||Files.size(FILE)>MAX_BYTES)throw new IOException();
            for(String line:Files.readAllLines(FILE,java.nio.charset.StandardCharsets.UTF_8)){
                if(line.isEmpty())continue;
                String[] f=line.split("\\t",-1);
                if(f.length!=6 || points.size()>=LIMIT){readOnly=true;continue;}
                try{
                    int color=Integer.parseInt(f[5]);
                    points.add(new Point(f[0],f[1],Integer.parseInt(f[2]),Integer.parseInt(f[3]),
                        Integer.parseInt(f[4]),StudioColors.valid(color)?color:0));
                }catch(NumberFormatException ignored){readOnly=true;}
            }
        }catch(IOException e){readOnly=true;}
        if(readOnly)StudioConfig.error="Could not read all waypoints. Original file protected.";
    }
    private static String clean(String text){return text.replace('\t',' ').replace('\r',' ').replace('\n',' ');}

    public static Point[] current(Minecraft game){
        // A world can be attached before its server entry is ready. Recheck the
        // actual scope key, not world identity, and never retain an old World.
        boolean isLocal=game.isSingleplayer();
        String id=null;
        if(game.world!=null){
            if(isLocal){
                if(game.getServer()!=null)id=game.getServer().getWorldSaveName();
            }else if(game.getCurrentServerEntry()!=null)id=game.getCurrentServerEntry().ip;
        }
        if(id==null || id.isEmpty()){
            source=null;scope="";current=EMPTY;return current;
        }
        int dim=game.world.dimension.id;
        if(!id.equals(source)||dim!=dimension||isLocal!=local){
            source=id;dimension=dim;local=isLocal;
            scope=clean((local?"local/":"server/")+source)+"/"+dimension;
            refresh();
        }
        return current;
    }
    private static void refresh(){
        current=points.stream().filter(p->p.scope.equals(scope)).toArray(Point[]::new);
    }
    public static void add(Minecraft game,String name,String x,String y,String z){
        current(game);
        if(scope.isEmpty()){StudioConfig.error="No persistent save or server address is available";return;}
        if(points.size()>=LIMIT){StudioConfig.error="Waypoint limit reached";return;}
        try{
            if(name.trim().isEmpty())throw new IllegalArgumentException();
            Point point=new Point(scope,clean(name.trim()),Integer.parseInt(x.trim()),Integer.parseInt(y.trim()),Integer.parseInt(z.trim()),StudioConfig.Mod.WAYPOINTS.get(0));
            points.add(point);
            if(!write())points.remove(point);
            refresh();
        }catch(IllegalArgumentException ex){StudioConfig.error="Enter a name and three whole coordinates";}
    }
    public static void remove(Point p){
        int i=points.indexOf(p);
        if(i>=0){
            points.remove(i);
            if(!write())points.add(i,p);
            refresh();
        }
    }
    private static boolean write(){
        Path FILE=target();
        if(readOnly){StudioConfig.error="Waypoint file unreadable. Original file protected.";return false;}
        ArrayList<String> lines=new ArrayList<>();
        for(Point p:points)lines.add(p.scope+"\t"+p.name+"\t"+p.x+"\t"+p.y+"\t"+p.z+"\t"+p.color);
        try{
            Files.createDirectories(FILE.getParent());
            Path temp=Files.createTempFile(FILE.getParent(),".gore1710-waypoints-", ".tmp");
            try{
                Files.write(temp,lines,java.nio.charset.StandardCharsets.UTF_8);
                if(Files.size(temp)>MAX_BYTES){StudioConfig.error="Waypoint file size limit reached";return false;}
                try{Files.move(temp,FILE,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
                catch(AtomicMoveNotSupportedException ex){Files.move(temp,FILE,StandardCopyOption.REPLACE_EXISTING);}
            }finally{Files.deleteIfExists(temp);}
            StudioConfig.error="";return true;
        }catch(IOException ex){StudioConfig.error="Could not save waypoints";return false;}
    }
    private Waypoints(){}
}
