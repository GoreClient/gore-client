package gg.gore.client.gui;

import gg.gore.client.studio.ChatFilterPreset;
import gg.gore.client.studio.ChatRule;
import gg.gore.menu.Iron;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import net.minecraft.client.gui.screen.Screen;
import org.lwjgl.input.Keyboard;

/** Read only. Incoming messages cannot move the row under a player's mouse. */
public final class ChatHistoryScreen extends IronScreen {
    public interface Source {
        List<String> gore$history();
        ChatRule gore$rule();
        void gore$channel(int tab,String query,String player,boolean exclude);
    }
    private static final String[] KINDS={"All","Mentions","Links"};
    private static final Pattern COLOR=Pattern.compile("(?i)§[0-9a-fk-or]");
    private static final float ROW=40;
    private final Screen parent;
    private final List<String> messages=new ArrayList<>(),matches=new ArrayList<>();
    private final StudioTextInput query=new StudioTextInput(256,"Find words. Put | between them");
    private final Scroll list=new Scroll();
    private int tab,selected;
    private String player="";
    private boolean exclude,started;

    public ChatHistoryScreen(Screen parent){
        this.parent=parent;
        ww=1160;
        query.changed=this::filter;
        query.enter=()->{if(ctrl())apply(shift());else copy(selected);};
    }
    public static boolean accepts(String raw,int tab,String player,String needle,boolean exclude){
        return new ChatRule(tab,needle,player,exclude).accepts(raw);
    }
    private Source source(){return (Source)minecraft.gui.getChat();}
    private void preset(int slot,boolean save){
        try{
            if(save){
                ChatFilterPreset.write(slot,tab,exclude,query.getText());
                say((tab==0&&query.getText().trim().isEmpty()?"Cleared":"Saved")+" filter "+slot+".");
            }else{
                String rule=ChatFilterPreset.read(slot);
                if(rule==null){say("Filter "+slot+" is empty. Hold Shift and click to save one here.");return;}
                tab=rule.charAt(0)-'0';
                exclude=rule.charAt(1)=='1';
                query.setText(rule.substring(2));
                filter();
                say("Loaded filter "+slot+".");
            }
        }catch(Exception error){say("Could not read or save the filter.");}
    }
    private void apply(boolean clear){
        source().gore$channel(clear?0:tab,clear?"":query.getText().trim(),player,!clear&&exclude);
        minecraft.gui.getChat().resetScroll();
        minecraft.openScreen(parent);
    }
    @Override public void init(){
        super.init();
        Keyboard.enableRepeatEvents(true);
        if(!started){
            started=true;
            ChatRule active=source().gore$rule();
            if(active!=null){query.setText(active.query);tab=active.tab;exclude=active.exclude;}
            type(query);
        }
        reload();
    }
    @Override public void removed(){super.removed();Keyboard.enableRepeatEvents(false);}
    private void reload(){
        messages.clear();
        player=minecraft.player==null?"":minecraft.player.getName().toLowerCase(Locale.ROOT);
        for(String raw:source().gore$history()){
            String text=COLOR.matcher(raw).replaceAll("").replace('\n',' ').replace('\r',' ');
            if(!text.trim().isEmpty())messages.add(text);
        }
        filter();
    }
    private void filter(){
        matches.clear();
        ChatRule rule=new ChatRule(tab,query.getText(),player,exclude);
        for(String text:messages)if(rule.accepts(text))matches.add(text);
        selected=0;list.set(0);
    }
    private void select(int index){
        selected=Math.max(0,Math.min(matches.size()-1,index));
        float y=selected*ROW;
        if(y<list.target)list.glide(y,System.nanoTime());
        else if(y+ROW>list.target+list.h)list.glide(y+ROW-list.h,System.nanoTime());
    }
    private void copy(int index){
        if(index<0||index>=matches.size())return;
        select(index);
        setClipboard(matches.get(index));
        say("Copied.");
    }
    @Override void back(){minecraft.openScreen(parent);}
    @Override protected void keyPressed(char ch,int key){
        if(key==Keyboard.KEY_F5)reload();else super.keyPressed(ch,key);
    }
    @Override boolean typed(char ch,int key){
        int page=Math.max(1,(int)(list.h/ROW)-1);
        switch(key){
            case Keyboard.KEY_TAB:tab=(tab+(shift()?2:1))%3;filter();return true;
            case Keyboard.KEY_UP:select(selected-1);return true;
            case Keyboard.KEY_DOWN:select(selected+1);return true;
            case Keyboard.KEY_PRIOR:select(selected-page);return true;
            case Keyboard.KEY_NEXT:select(selected+page);return true;
            case Keyboard.KEY_RETURN:case Keyboard.KEY_NUMPADENTER:query.enter.run();return true;
            default:
                if(ch<32&&key!=Keyboard.KEY_BACK)return false;
                type(query);query.keyPressed(ch,key);return true;
        }
    }
    @Override void paint(){
        dim(.38f);
        shell("Chat history",0,0,0,0,false);
        close(this::back);
        float x=wx+28,y=wy+112,right=wx+ww-28,bottom=wy+wh-26;
        float at=chips("kind",KINDS,tab,x,y+4,40,22,16,i->{tab=i;filter();})+20;
        icon("again","undo","Load new messages (F5)",right-48,y,48,false,this::reload);
        field("query",query,at,y,right-48-12-at,48,"search");

        float top=y+66,h=bottom-66-top,w=ww-56-32;
        float from=open(list,x,top,w,h,matches.size()*ROW);
        for(int i=Math.max(0,(int)(list.pos/ROW));i<matches.size();i++){
            float ry=from+i*ROW;
            if(!seen(ry,ROW))break;
            boolean hot=over(x,ry,w,ROW),mine=i==selected;
            forge.shade("line"+i,x,ry,w,ROW-2,10,hot||mine,mine?.8f:.5f);
            Iron.text(shown(matches.get(i),w-28),x+14,ry+ROW/2-1,20,Iron.THIN,hot||mine?Iron.LIT:Iron.INK);
            int one=i;
            hit("line"+i,x,ry,w,ROW,()->copy(one)).quiet();
        }
        shut(wx+ww-41);
        if(matches.isEmpty())Iron.center(messages.isEmpty()?"No messages yet":"No message like that",x,ww-56,top+h/2,28,Iron.BOLD,Iron.INK);

        float by=bottom-50;
        at=x;
        at+=word("only",exclude?"Hide these":"Only these",at,by,50,exclude,()->{exclude=!exclude;filter();})+18;
        for(int slot=1;slot<=3;slot++){
            int one=slot;
            button("slot"+slot,""+slot,at,by,50,50,21,false,()->preset(one,shift()));
            if(over(at,by,50,50)||at("slot"+slot))forge.tip("Load filter "+slot+". Shift and click saves",at+25,by-46,wx+8,wx+ww-8);
            at+=56;
        }
        Iron.text(matches.size()==1?"1 message, click to copy":matches.size()+" messages, click to copy",at+14,by+25,19,Iron.THIN,Iron.SOFT);
        right-=wide("Filter live chat");
        word("live","Filter live chat",right,by,50,true,()->apply(false));
        right-=wide("Show all chat")+10;
        word("clear","Show all chat",right,by,50,false,()->apply(true));
    }
    /** A long line starts near the words that were looked for. */
    private String shown(String s,float room){
        if(Iron.width(s,20,Iron.THIN)<=room)return s;
        int pos=s.toLowerCase(Locale.ROOT).indexOf(query.getText().trim().toLowerCase(Locale.ROOT));
        if(pos>40)s="..."+s.substring(s.offsetByCodePoints(pos,-Math.min(24,s.codePointCount(0,pos))));
        return Iron.fit(s,room,20,Iron.THIN);
    }
}
