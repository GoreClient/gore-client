package gg.gore.client.studio;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

public final class PackProfiles {
    private PackProfiles(){}
    private static Path file(int slot)throws IOException{
        if(slot<1||slot>4)throw new IOException("Invalid pack profile");
        return Paths.get("config","gore-packs-"+slot+".properties");
    }
    public static List<String> load(int slot)throws IOException{
        StudioSettingsFile.Version disk=StudioSettingsFile.read(file(slot));
        if(!disk.exists())return null;
        Properties p=disk.properties;
        int count;
        try{count=Integer.parseInt(p.getProperty("count"));}
        catch(NumberFormatException e){throw new IOException("Invalid pack count",e);}
        if(count<0||count>512)throw new IOException();
        List<String> packs=new ArrayList<>();
        for(int i=0;i<count;i++){
            String name=p.getProperty("pack."+i);
            if(name==null||name.isEmpty()||packs.contains(name))throw new IOException();
            packs.add(name);
        }
        return packs;
    }
    public static void save(int slot,List<String> names)throws IOException{
        if(names.size()>512||names.contains(null)||names.contains("")||new java.util.HashSet<>(names).size()!=names.size())
            throw new IOException("Invalid or duplicate pack names");
        Properties p=new Properties();
        p.setProperty("count",Integer.toString(names.size()));
        for(int i=0;i<names.size();i++)p.setProperty("pack."+i,names.get(i));
        StudioSettingsFile.replace(file(slot),StudioSettingsFile.read(file(slot)),p);
    }
}
