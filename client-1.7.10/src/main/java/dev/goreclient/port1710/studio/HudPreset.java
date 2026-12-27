package dev.goreclient.port1710.studio;

import dev.goreclient.port1710.hud.HudOptions;
import dev.goreclient.port1710.hud.HudProfiles;
import dev.goreclient.port1710.hud.HudProfiles.Profile;
import dev.goreclient.port1710.hud.HudProfiles.Widget;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;

/** Portable HUD layouts contain only widget settings and visibility, never game or account data. */
public final class HudPreset {
    private static final String HEADER="Gore HUD 1";
    private final Properties data;
    private final EnumSet<Widget> visible;

    private HudPreset(Properties data,EnumSet<Widget> visible){
        this.data=data;
        this.visible=visible;
    }

    public static HudPreset blank(){return new HudPreset(new Properties(),EnumSet.noneOf(Widget.class));}

    private static Set<String> keys(Widget widget){
        Set<String> keys=new HashSet<>();
        java.util.Collections.addAll(keys,"x","y","scale","color","bg","shadow","format");
        if(widget==Widget.CPS)java.util.Collections.addAll(keys,"divider","hideSeconds","caption");
        if(widget==Widget.CUSTOM_TEXT)keys.add("caption");
        for(HudOptions.Control option:HudOptions.menu(widget))keys.add(option.name());
        return keys;
    }

    /** Left out of a shared layout. A position is always kept once the player has chosen one. */
    private static String initial(String key){
        switch(key){
            case "scale":return "100";
            case "shadow":return "true";
            case "color":case "bg":case "format":case "divider":case "hideSeconds":return "0";
            case "caption":return "";
            default:return null;
        }
    }

    static HudPreset capture(Properties all,Profile source,EnumSet<Widget> enabled){
        HudPreset result=blank();
        result.visible.addAll(enabled);
        for(Widget widget:Widget.values()){
            String prefix="hud."+source.ordinal()+"."+widget.ordinal()+".";
            for(String key:keys(widget)){
                String value=all.getProperty(prefix+key);
                if(value!=null&&!value.equals(initial(key)))
                    result.data.setProperty(widget.name()+"."+key,value);
            }
        }
        return result;
    }

    public static HudPreset current(){
        HudProfiles profiles=HudProfiles.get();
        EnumSet<Widget> enabled=EnumSet.noneOf(Widget.class);
        for(Widget widget:Widget.values())if(profiles.enabled(widget))enabled.add(widget);
        return capture(StudioConfig.draft(),profiles.current(),enabled);
    }

    /** Any profile, also one that is not in use. */
    public static HudPreset of(Profile profile){
        return capture(StudioConfig.draft(),profile,HudProfiles.get().widgets(profile));
    }

    public String encode() throws IOException {
        Properties transfer=new Properties();
        transfer.putAll(data);
        for(Widget widget:visible)transfer.setProperty(widget.name()+".visible","true");
        StringWriter text=new StringWriter();
        transfer.store(text,HEADER);
        return text.toString();
    }

    public static HudPreset decode(String text) throws IOException {
        if(text==null||text.length()>65536||!text.replace("\r\n","\n").startsWith("#"+HEADER+"\n"))
            throw new IOException("Copy a Gore HUD layout first.");
        try{
            Properties input=new Properties();
            input.load(new StringReader(text));
            HudPreset result=blank();
            for(String name:input.stringPropertyNames()){
                int dot=name.indexOf('.');
                if(dot<=0)throw new IllegalArgumentException();
                Widget widget=Widget.valueOf(name.substring(0,dot));
                String key=name.substring(dot+1),value=input.getProperty(name);
                if(key.equals("visible")&&value.equals("true"))result.visible.add(widget);
                else if(keys(widget).contains(key))result.data.setProperty(name,value);
                else throw new IllegalArgumentException();
            }
            result.snapshot(Profile.STANDARD);
            return result;
        }catch(IllegalArgumentException invalid){throw new IOException("Invalid or unsupported Gore HUD layout.",invalid);}
    }

    Properties snapshot(Profile target){
        Properties values=new Properties();
        for(String name:data.stringPropertyNames()){
            int dot=name.indexOf('.');
            Widget widget=Widget.valueOf(name.substring(0,dot));
            values.setProperty("hud."+target.ordinal()+"."+widget.ordinal()+name.substring(dot),data.getProperty(name));
        }
        return StudioConfig.normalizeHud(values);
    }
    public EnumSet<Widget> enabled(){return visible.clone();}
}
