package dev.goreclient.port1710.studio;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Local display rules only. No chat persistence, network or command behavior. */
public final class ChatRule {
    private static final Pattern COLOR=Pattern.compile("(?i)[\u00a7\u0015][0-9a-fk-or]");
    public final int tab;
    public final String query;
    public final boolean exclude;
    private final String player;
    private final List<String> phrases=new ArrayList<>();

    public ChatRule(int tab,String query,String player,boolean exclude){
        this.tab=tab;
        this.query=query;
        this.player=player.toLowerCase(Locale.ROOT);
        this.exclude=exclude;
        StringBuilder phrase=new StringBuilder();
        for(int i=0;i<query.length();i++){
            char c=query.charAt(i);
            if(c=='\\'&&i+1<query.length()&&(query.charAt(i+1)=='|'||query.charAt(i+1)=='\\')){
                phrase.append(query.charAt(++i));
            }else if(c=='|'){
                add(phrase);
            }else phrase.append(c);
        }
        add(phrase);
    }

    private void add(StringBuilder phrase){
        String term=phrase.toString().trim().toLowerCase(Locale.ROOT);
        if(!term.isEmpty()&&!phrases.contains(term))phrases.add(term);
        phrase.setLength(0);
    }

    public static String plain(String text){return COLOR.matcher(text).replaceAll("");}
    public boolean isOpen(){return tab==0&&phrases.isEmpty();}
    public boolean accepts(String raw){
        String value=plain(raw).toLowerCase(Locale.ROOT);
        if(tab==1&&!mentions(value))return false;
        if(tab==2&&!value.contains("https://")&&!value.contains("http://")&&!value.contains("www."))return false;
        if(phrases.isEmpty())return true;
        for(String word:phrases)if(value.contains(word))return !exclude;
        return exclude;
    }

    private boolean mentions(String text){
        if(player.isEmpty())return false;
        for(int at=text.indexOf(player);at>=0;at=text.indexOf(player,at+1)){
            int end=at+player.length();
            if((at==0||!nameChar(text.charAt(at-1)))&&(end==text.length()||!nameChar(text.charAt(end))))return true;
        }
        return false;
    }
    private static boolean nameChar(char c){
        return c=='_'||c>='a'&&c<='z'||c>='0'&&c<='9';
    }
}
