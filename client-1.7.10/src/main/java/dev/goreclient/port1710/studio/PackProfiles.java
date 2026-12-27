package dev.goreclient.port1710.studio;

import dev.goreclient.port1710.guard.PortFolders;
import dev.goreclient.port1710.guard.ProtectedProperties;
import java.io.IOException;
import java.util.*;

/** Display order (highest priority first). Pack names are identifiers, never joined to a path. */
public final class PackProfiles {
    private final ProtectedProperties file;
    private final int slot;
    private boolean loaded;
    public PackProfiles(int slot){
        if(slot<1||slot>4)throw new IllegalArgumentException("Unknown slot");
        this.slot=slot;
        String leaf="packs-"+slot+".properties";
        file=new ProtectedProperties(()->PortFolders.config(leaf),1024*1024,leaf);
    }
    public int slot(){return slot;}
    private static void validate(List<String> names) throws IOException {
        if(names.size()>512||new HashSet<>(names).size()!=names.size())throw new IOException("Invalid pack order");
        for(String name:names){
            if(name==null||name.isEmpty()||name.length()>255||name.equals(".")||name.equals("..")
                    ||name.indexOf('/')!=-1||name.indexOf('\\')!=-1||name.indexOf(':')!=-1)
                throw new IOException("Invalid pack name");
            for(int i=0;i<name.length();i++)if(Character.isISOControl(name.charAt(i)))throw new IOException("Invalid control");
        }
    }
    private static List<String> decode(Properties p)throws IOException{
        if(!"1".equals(p.getProperty("format")))throw new IOException("Unsupported pack slot");
        int count;
        try{count=Integer.parseInt(p.getProperty("count"));}
        catch(NumberFormatException ex){throw new IOException("Invalid count",ex);}
        if(count<0||count>512||p.size()!=count+2)throw new IOException("Invalid count");
        List<String> names=new ArrayList<>(count);
        for(int i=0;i<count;i++)names.add(p.getProperty("pack."+i));
        validate(names);
        return names;
    }
    public List<String> load()throws IOException{
        Properties p=file.load(PackProfiles::decode);
        loaded=true;
        return p.isEmpty()?null:decode(p);
    }
    /** Saving requires a prior inspection. The file must remain unchanged after consent. */
    public void save(List<String> names)throws IOException{
        if(!loaded)throw new IOException("Look up this slot before replacing it");
        validate(names);
        Properties p=new Properties();p.setProperty("format","1");p.setProperty("count",Integer.toString(names.size()));
        for(int i=0;i<names.size();i++)p.setProperty("pack."+i,names.get(i));
        file.save(p,"Gore 1.7.10 local pack profile");
    }
}
