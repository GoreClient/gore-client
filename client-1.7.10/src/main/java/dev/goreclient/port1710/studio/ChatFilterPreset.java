package dev.goreclient.port1710.studio;

import dev.goreclient.port1710.guard.PortFolders;
import dev.goreclient.port1710.guard.ProtectedProperties;
import java.io.IOException;
import java.util.Properties;

/** Explicitly saved filter rules only. No chat messages or player identity. */
public final class ChatFilterPreset {
    private ChatFilterPreset(){}
    private static final ProtectedProperties FILE=new ProtectedProperties(
        ()->PortFolders.config("chat-filters.properties"),64*1024,"chat-filters.properties");
    private static Properties rules;

    private static Properties rules()throws IOException{
        if(rules==null)rules=FILE.load(values->{});
        return rules;
    }
    public static String read(int slot)throws IOException{
        String rule=rules().getProperty("rule."+slot);
        if(rule==null)return null;
        if(!rule.matches("v2:[0-2][01].{0,256}"))throw new IOException("Invalid chat filter");
        return rule.substring(3);
    }
    public static void write(int slot,int tab,boolean exclude,String text)throws IOException{
        Properties next=new Properties();
        next.putAll(rules());
        String key="rule."+slot;
        if(tab==0&&text.trim().isEmpty())next.remove(key);
        else next.setProperty(key,"v2:"+tab+(exclude?"1":"0")+text);
        FILE.save(next,"Gore 1.7.10 chat filters");
        rules=next;
    }
}
