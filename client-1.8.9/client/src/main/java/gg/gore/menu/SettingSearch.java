package gg.gore.menu;

import java.util.Locale;

/** Finds a setting inside a mod by the words a player would type. */
public final class SettingSearch {
    private SettingSearch(){}
    /** What players type, and the word the menu uses. */
    private static final String[][] SAME={{"crouch","sneak"},{"shifting","sneak"},{"colour","color"},{"transparency","opacity"},{"alpha","opacity"},
        {"size","scale"},{"rounded","corner"},{"keybind","key"},{"bobber","rod"},{"eating","food"}};

    /** Below 0 when it is no match, otherwise lower is better. title: the setting, mod: what it belongs to. */
    public static int rank(String title,String mod,String query){
        String name=plain(title),owner=plain(mod),text=plain(query);
        if(text.length()<2||name.isEmpty())return -1;
        if(name.equals(text))return 0;
        if(name.startsWith(text))return 1;
        int worst=0;
        boolean own=false;
        for(String word:text.split(" ")){
            int here=match(name,word);
            if(here<0){
                // The other words may name the mod: "1.7 sneak", "fps color".
                if(match(owner,word)<0)return -1;
                here=1;
            }else own=true;
            worst=Math.max(worst,here);
        }
        return own?2+worst:-1;
    }
    /** 0: a word starts with it, 1: another name for a word, 2: somewhere inside a word. */
    private static int match(String text,String word){
        if((" "+text).contains(" "+word))return 0;
        if(word.length()>=3)for(String[] same:SAME)if(same[0].startsWith(word)&&(" "+text).contains(" "+same[1]))return 1;
        return word.length()>=3&&(text.contains(word)||text.replace(" ","").contains(word))?2:-1;
    }
    private static String plain(String s){
        return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}.%]+"," ").trim();
    }
}
