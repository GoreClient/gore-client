package gg.gore.client.studio;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/** Explicitly saved filter rules only. No chat messages or player identity. */
public final class ChatFilterPreset {
    private ChatFilterPreset(){}
    private static final Path FILE=Paths.get("config","gore-chat-filters.properties");
    public static String read(int slot)throws IOException{
        String s=StudioSettingsFile.read(FILE).properties.getProperty("rule."+slot);
        if(s==null)return null;
        boolean alternatives=s.startsWith("v2:");
        if(alternatives)s=s.substring(3);
        if(!s.matches(alternatives?"[0-2][01].{0,256}":"[0-2][01].{0,128}"))throw new IOException("Invalid chat filter");
        if(alternatives)return s;
        String old=s.substring(2);
        String escaped=old.replace("\\","\\\\").replace("|","\\|");
        return s.substring(0,2)+escaped;
    }
    public static void write(int slot,int tab,boolean exclude,String text)throws IOException{
        StudioSettingsFile.Version old=StudioSettingsFile.read(FILE);
        Properties next=new Properties();
        next.putAll(old.properties);
        String key="rule."+slot;
        if(tab==0&&text.trim().isEmpty())next.remove(key);
        else next.setProperty(key,"v2:"+tab+(exclude?"1":"0")+text);
        StudioSettingsFile.replace(FILE,old,next);
    }
}
