package dev.goreclient.port1710.gui;

import dev.goreclient.port1710.hud.HudOptions;
import dev.goreclient.port1710.hud.HudOptions.Control;
import dev.goreclient.port1710.hud.HudOverlay;
import dev.goreclient.port1710.hud.HudProfiles;
import dev.goreclient.port1710.hud.HudProfiles.Profile;
import dev.goreclient.port1710.hud.HudProfiles.Widget;
import dev.goreclient.port1710.hud.PinnedItems;
import dev.goreclient.port1710.party.Party;
import dev.goreclient.port1710.party.TeamTagger;
import dev.goreclient.port1710.performance.RenderOptions;
import dev.goreclient.port1710.studio.*;
import dev.goreclient.port1710.studio.StudioConfig.Layout;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import gg.gore.menu.Doll;
import gg.gore.menu.Forge;
import gg.gore.menu.GoreTitle;
import gg.gore.menu.Iron;
import gg.gore.menu.Look;
import gg.gore.menu.SettingSearch;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.options.ChatOptionsScreen;
import dev.goreclient.port1710.adapter.LegacyGuiGl;
import net.minecraft.entity.Entity;
import net.minecraft.client.resource.Identifier;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

/** The menu on right shift: mods and their options, the HUD editor, cosmetics, party and Gore's own settings. */
public final class StudioScreen extends IronScreen {
    private enum Page { HUD, MODS, PERFORMANCE, CONTROLS, WAYPOINTS, COSMETICS, PROFILES, PARTY, TEAM }
    private static final String[] GROUPS={"All","HUD","Camera","Controls","Visual","Interface","World"};
    private static final Mod[] MODS=Mod.values();
    private static final Widget[] WIDGETS=Widget.values();

    private final Screen parent;
    private boolean titleParent;
    private Page page;
    private Mod detail;
    private Widget hudDetail;
    private boolean detailFromHud,fromDetail;
    private final Scroll tray=new Scroll(),options=new Scroll(),other=new Scroll();
    private StudioInput.Action capture;
    private boolean savePrompt;
    private CrosshairCanvas saveEditor;

    public StudioScreen(Screen parent,boolean editHud){this.parent=parent;page=editHud?Page.HUD:Page.MODS;}
    public static StudioScreen fromTitle(Screen parent,boolean cosmetics){
        StudioScreen result=new StudioScreen(parent,false);
        result.titleParent=true;
        result.page=cosmetics?Page.COSMETICS:Page.CONTROLS;
        return result;
    }
    public static StudioScreen newWaypoint(Screen parent){
        StudioScreen result=new StudioScreen(parent,false);
        result.page=Page.WAYPOINTS;result.addPoint=true;return result;
    }
    /** Party members and invites, or the players marked for the team tagger. */
    public static StudioScreen people(Screen parent,boolean party){
        StudioScreen result=new StudioScreen(parent,false);
        result.page=party?Page.PARTY:Page.TEAM;return result;
    }

    // ---- where we are

    private boolean browsing(){return page==Page.MODS&&detail==null&&hudDetail==null;}
    private boolean settings(){return page==Page.CONTROLS||page==Page.PERFORMANCE||page==Page.PROFILES;}
    private boolean folk(){return page==Page.PARTY||page==Page.TEAM||page==Page.WAYPOINTS;}
    private void leaveParts(){
        pickNothing();type(null);capture=null;focus=null;
        editing=deleting=null;pending=null;
        if(caption!=null){caption=null;captionOwner=null;StudioConfig.save();}
    }
    private void open(Page next){
        leaveParts();say("");
        if(next!=page||detail!=null||hudDetail!=null)other.set(0);
        if(next!=Page.HUD){back=null;}
        fromDetail=folkOf(next)!=null&&folkOf(next)==detail;
        page=next;detail=null;hudDetail=null;widget=null;addPoint=false;point=null;
        lastQuery=null;jump=null;aim(null);
    }
    private static Mod folkOf(Page page){return page==Page.PARTY?Mod.PARTY:page==Page.TEAM?Mod.TEAM_TAGGER:page==Page.WAYPOINTS?Mod.WAYPOINTS:null;}
    private void show(Object entry,boolean fromHud){
        open(Page.MODS);
        detailFromHud=fromHud;options.set(0);
        if(entry instanceof Mod)detail=(Mod)entry;else hudDetail=(Widget)entry;
    }
    private void go(int tab){
        if(tab==1){leaveParts();minecraft.openScreen(new PackLibraryScreen(this));return;}
        open(tab==0?Page.MODS:tab==2?Page.COSMETICS:Page.PARTY);
    }
    /** From the page with resource packs. */
    void from(int tab,boolean gear,boolean hud){
        if(gear)open(Page.CONTROLS);else if(hud)open(Page.HUD);else go(tab);
        minecraft.openScreen(this);
    }
    /** The other page closes the whole menu. */
    void closeFrom(Screen page){
        close();
        if(savePrompt&&minecraft.screen==page)minecraft.openScreen(this);
    }
    boolean world(){return minecraft!=null&&minecraft.world!=null&&!titleParent;}
    @Override void place(){
        ww=savePrompt?700:1256;
        super.place();
        if(StudioConfig.left&&!savePrompt)wx=Math.min(wx,24);
    }
    @Override float wh(){return savePrompt?330:800;}

    // ---- leaving

    void close(){
        if(savePrompt)return;
        leaveParts();release();
        if(StudioConfig.save())minecraft.openScreen(parent);
        else {savePrompt=true;saveEditor=null;stale();}
    }
    void returnFromCrosshair(CrosshairCanvas editor){
        if(!StudioConfig.save()){savePrompt=true;saveEditor=editor;}
        minecraft.openScreen(this);
    }
    private void keepEditing(){
        CrosshairCanvas editor=saveEditor;
        savePrompt=false;saveEditor=null;focus=null;stale();
        if(editor!=null)minecraft.openScreen(editor);
    }
    private void resolveSave(boolean discard){
        if(discard)StudioConfig.discardUnsaved();
        else if(!StudioConfig.retrySave())return;
        boolean leave=saveEditor==null;
        savePrompt=false;saveEditor=null;focus=null;
        if(leave)minecraft.openScreen(parent);
    }
    public void closeFromKey(){
        if(savePrompt){keepEditing();return;}
        if(capture==null&&typing()==null)close();
    }
    @Override void back(){
        if(savePrompt){keepEditing();return;}
        if(capture!=null){capture=null;say("");return;}
        if(picking()){pickNothing();return;}
        if(typing()==search&&!search.getText().isEmpty()){clearSearch();return;}
        if(typing()!=null&&!addPoint&&editing==null){type(null);StudioConfig.save();return;}
        if(editing!=null||deleting!=null){editing=deleting=null;pending=null;type(null);return;}
        if(page==Page.HUD&&widget!=null){
            if(back!=null)show(back,detailFromHud);else widget=null;
            return;
        }
        if(detail!=null||hudDetail!=null){backFromDetail();return;}
        if(addPoint&&(fromDetail||!points().isEmpty())){addPoint=false;point=null;type(null);return;}
        if(browsing()&&!search.getText().isEmpty()){clearSearch();return;}
        if(fromDetail){show(folkOf(page),false);return;}
        close();
    }
    private void backFromDetail(){
        if(!detailFromHud||hudDetail==null){open(Page.MODS);return;}
        Widget chosen=hudDetail;
        open(Page.HUD);widget=chosen;
    }
    @Override boolean clicked(float x,float y,int button){
        if(capture==null)return false;
        bind(-100+button);return true;
    }
    @Override boolean typed(char ch,int key){
        if(savePrompt)return false;
        if(capture!=null){bind(key==Keyboard.KEY_BACK?0:key);return true;}
        if(page!=Page.HUD&&key==Keyboard.KEY_F&&ctrl()||browsing()&&key==Keyboard.KEY_SLASH){
            if(!browsing())open(Page.MODS);
            type(search);search.selectAll();return true;
        }
        if(browsing()&&!ctrl()&&Character.isLetterOrDigit(ch)&&key!=StudioInput.Action.STUDIO.key){
            focus=null;type(search);search.keyPressed(ch,key);return true;
        }
        if(page==Page.HUD&&widget!=null){
            int dx=key==Keyboard.KEY_LEFT?-1:key==Keyboard.KEY_RIGHT?1:0,dy=key==Keyboard.KEY_UP?-1:key==Keyboard.KEY_DOWN?1:0;
            if(dx!=0||dy!=0){
                int step=shift()?5:1;
                measureWidget(widget);
                Layout l=StudioConfig.layout(widget);
                int i=widget.ordinal();
                put(l,HudSnap.clamp(HudSnap.clamp(l.x,widths[i],width)+dx*step,widths[i],width),
                    HudSnap.clamp(HudSnap.clamp(l.y,heights[i],height)+dy*step,heights[i],height));
                StudioConfig.save();return true;
            }
        }
        if(focus!=null&&focus.startsWith("card")&&key==Keyboard.KEY_SPACE)for(Object entry:results)
            if(focus.equals("card"+id(entry))){toggle(entry);return true;}
        return false;
    }

    // ---- one picture

    private Skins self;
    private final List<Skins> faces=new ArrayList<>();
    private int[] capes=new int[0];
    private List<Party.Row> rows=new ArrayList<>();
    @Override void before(){
        if(titleParent)GoreTitle.backdrop(minecraft);
        if(savePrompt)return;
        if(page==Page.COSMETICS&&wardrobe==0){
            self=Skins.self(minecraft);
            capes=new int[CAPES.length];
            for(int i=0;i<CAPES.length;i++)capes[i]=Skins.id(minecraft,GoreCosmetics.texture(CAPES[i]));
        }
        if(page==Page.PARTY||page==Page.TEAM){
            rows=page==Page.PARTY?Party.rows():TeamTagger.rows();
            faces.clear();
            for(Party.Row r:rows)faces.add(Skins.named(minecraft,r.title.replace(" (you)","")));
        }
    }
    @Override void paint(){
        if(savePrompt){dim(.6f);paintSavePrompt();return;}
        if(page==Page.HUD){dim(.27f);paintHud();return;}
        dim(.38f);
        boolean options=detail!=null||hudDetail!=null,hole=options&&preview()&&tone==0&&world();
        float px=wx+28,py=wy+188,ph=previewHeight();
        Iron.window(wx,wy,ww,wh,28,91,hole?28:0,hole?188:0,hole?360:0,hole?ph:0);
        Iron.splash(wx+ww-3,wy+wh-3,660,26,options||settings()?.5f:1);
        if(options)paintOptions(px,py,ph);
        else switch(page){
            case MODS:paintMods();break;
            case PERFORMANCE:case CONTROLS:case PROFILES:paintSettings();break;
            case COSMETICS:paintCosmetics();break;
            default:paintFolk();
        }
        Iron.flush();
        forge.mark(wx+32,wy-34,140,true);
        if(world())hit("crest",wx+32,wy-34,89,140,()->open(Page.HUD)).quiet();
        head(page==Page.MODS?0:page==Page.COSMETICS?2:folk()?3:-1,settings(),this::go,world()?()->open(Page.HUD):null,()->open(Page.CONTROLS),this::close);
    }
    private float bottom(){return wy+wh-26;}
    private float rail(){return wx+ww-41;}
    private void paintSavePrompt(){
        shell("Your settings were not saved",0,0,0,0,false);
        close(this::keepEditing);
        Iron.lines(StudioConfig.saveProblem(),wx+36,wy+130,ww-72,22,28,Iron.BOLD,Iron.WARN,2);
        Iron.text("Leaving now undoes only what was not saved.",wx+36,wy+196,20,Iron.THIN,Iron.SOFT);
        float x=wx+36,y=wy+wh-86;
        x+=word("retry","Try again",x,y,52,true,()->resolveSave(false))+10;
        x+=word("keep","Keep editing",x,y,52,false,this::keepEditing)+10;
        word("leave","Leave without saving",x,y,52,false,()->resolveSave(true));
    }
    /** Something with words under a picture, on iron or on blood. */
    private void shaded(String part,String text,float x,float w,float y,float size,boolean on,boolean hot){
        String s=Iron.fit(text,w,size,Iron.BOLD);
        if(on)Iron.center(s,x,w,y+2,size,Iron.BOLD,Iron.CLOT);
        Iron.center(s,x,w,y,size,Iron.BOLD,forge.words(part,on,hot,Iron.CARD,Iron.ON_WORD));
    }
    private void picture(String part,String icon,float x,float y,float size,boolean on,boolean hot){
        if(on)Iron.icon(icon,x,y+3,size,Iron.CLOT);
        Iron.icon(icon,x,y,size,on?forge.words(part,true,false,Iron.IDLE,Iron.ON_ICON):hot?Iron.IDLE_HOT:Iron.IDLE);
    }
    private void empty(String icon,String title,String help){
        float x=wx+28,y=wy+186,h=bottom()-y;
        Iron.icon(icon,wx+ww/2-70,y+h/2-150,140,Iron.DEAD);
        Iron.center(title,x,ww-56,y+h/2+26,30,Iron.BOLD,Iron.INK);
        float w=Math.min(620,Iron.width(help,22,Iron.THIN)+1);
        if(w<620)Iron.center(help,x,ww-56,y+h/2+70,22,Iron.THIN,Iron.SOFT);
        else Iron.lines(help,wx+ww/2-w/2,y+h/2+70,w,22,28,Iron.THIN,Iron.SOFT,3);
    }

    // ---- mods

    private String group="All",lastGroup,lastQuery;
    private final StudioTextInput search=new StudioTextInput(40,"Search mods and settings");
    {
        search.changed=()->{tray.set(0);stale();};
        search.enter=this::openFirst;
        tray.step=192;
    }
    private final List<Object> results=new ArrayList<>();
    /** A setting inside a mod or widget. part: its group in a mod with groups, otherwise -1. */
    private static final class Found {
        final Object entry;
        final String title,key;
        final int part,rank;
        Found(Object entry,String title,String key,int part,int rank){this.entry=entry;this.title=title;this.key=key;this.part=part;this.rank=rank;}
    }
    private final List<Found> settings=new ArrayList<>();
    private String jump;
    private void openFirst(){
        find();
        if(search.getText().trim().isEmpty())return;
        if(!results.isEmpty())show(results.get(0),false);
        else if(!settings.isEmpty()){Found first=settings.get(0);show(first);focus=first.key;}
    }
    private void show(Found f){
        if(f.part>=0)part((Mod)f.entry,f.part);
        if(f.entry instanceof Page)open((Page)f.entry);else show(f.entry,false);
        jump=f.key;aim(f.key);
    }
    private static String[] parts(Mod m){return m==Mod.PARTICLE_STYLE?PARTICLE_LABELS:m==Mod.VANILLA_HUD?VANILLA_LABELS:m==Mod.ITEM_POSE?ITEM_LABELS:null;}
    private int part(Mod m){return m==Mod.PARTICLE_STYLE?particleGroup:m==Mod.VANILLA_HUD?vanillaGroup:itemGroup;}
    private void part(Mod m,int one){if(m==Mod.PARTICLE_STYLE)particleGroup=one;else if(m==Mod.VANILLA_HUD)vanillaGroup=one;else itemGroup=one;}
    /** Reads the very rows the option pages show, so a new setting is found without being listed anywhere else. */
    private void findSettings(String needle){
        settings.clear();
        if(needle.length()<2)return;
        for(Mod m:MODS){
            if(!inGroup(m)||unavailable(m))continue;
            String[] parts=parts(m);
            if(parts==null){List<Row> rows=new ArrayList<>();modRows(m,rows);collect(m,null,-1,rows,needle);continue;}
            int before=part(m);
            for(int i=0;i<parts.length;i++){
                part(m,i);
                List<Row> rows=new ArrayList<>();
                modRows(m,rows);collect(m,parts[i],i,rows,needle);
            }
            part(m,before);
        }
        for(Widget w:WIDGETS)if(inGroup(w)&&w.offered()){List<Row> rows=new ArrayList<>();widgetRows(w,rows);collect(w,null,-1,rows,needle);}
        if(group.equals("All")){List<Row> rows=new ArrayList<>();lookRows(rows);collect(Page.CONTROLS,null,-1,rows,needle);rows.clear();performanceRows(rows,false);collect(Page.PERFORMANCE,null,-1,rows,needle);}
        // Those rows made a text field for the widget they belong to.
        caption=null;captionOwner=null;
        settings.sort(java.util.Comparator.comparingInt(f->f.rank));
    }
    private void collect(Object entry,String part,int index,List<Row> rows,String needle){
        for(Row row:rows){
            if(row.key.equals("reset")||row.key.equals("restart"))continue;
            String name=row.key.equals("shapes")?"Shape":row.title;
            if(name.isEmpty())continue;
            String shown=part==null?name:part+": "+name;
            int rank=SettingSearch.rank(shown,title(entry),needle);
            if(rank<0)continue;
            // Every widget has the same look settings. They come after what only one mod has.
            settings.add(new Found(entry,shown,row.key,index,entry instanceof Mod?rank:rank+10));
        }
    }
    private void clearSearch(){search.setText("");tray.set(0);}
    static boolean unavailable(Mod m){
        return m==Mod.RAW&&!StudioInput.rawSupported||m==Mod.CHUNK_FADE&&!RenderOptions.chunkFadeAvailable()||m==Mod.CLEAR_GLASS&&!dev.goreclient.port1710.performance.ClearGlass.offered();
    }
    private static String widgetName(Widget w){return w==Widget.CPS?"CPS":w==Widget.COORDINATES?"Coordinates":w.label;}
    private static String title(Object entry){return entry==Page.CONTROLS?"Settings":entry==Page.PERFORMANCE?"Performance":entry instanceof Mod?((Mod)entry).title:widgetName((Widget)entry);}
    private static String id(Object entry){return entry instanceof Page?"gear":entry instanceof Mod?"mod"+((Mod)entry).name():"hud"+((Widget)entry).name();}
    private static boolean on(Object entry){return entry instanceof Page||(entry instanceof Mod?((Mod)entry).enabled:HudProfiles.get().enabled((Widget)entry));}
    private void toggle(Object entry){
        boolean was=on(entry);
        if(entry instanceof Mod)toggleMod((Mod)entry);else attempt(()->HudProfiles.get().toggle((Widget)entry));
        if(entry instanceof Widget&&((Widget)entry).ownText())lastQuery=null;   // the next one may be offered now
        if(!was&&on(entry))forge.beat();
    }
    private void toggleMod(Mod m){
        if(unavailable(m)){say(m.title+" does not work here. "+missing(m));return;}
        m.enabled=!m.enabled;
        if(m==Mod.RAW)StudioInput.applyRaw();
        if(m==Mod.ENHANCED_AO&&minecraft.world!=null&&minecraft.worldRenderer!=null&&minecraft.options.ambientOcclusion==2)minecraft.worldRenderer.reload();
        boolean saved=StudioConfig.save();
        if(m==Mod.CHUNK_FADE&&saved&&m.enabled!=Boolean.getBoolean("gore.performance.chunkFade"))say("Chunk Fade: restart Minecraft to apply.");
    }
    private static String missing(Mod m){return m==Mod.CHUNK_FADE||m==Mod.CLEAR_GLASS?"It needs Gore's own terrain engine.":"This computer has no raw mouse input.";}
    private void find(){
        if(group.equals(lastGroup)&&search.getText().equals(lastQuery))return;
        lastGroup=group;lastQuery=search.getText();
        String needle=lower(lastQuery.trim());
        results.clear();
        findSettings(needle);
        // Put the common visual and HUD controls within the first screen.
        include(Mod.CROSSHAIR,needle);
        include(Widget.FPS,needle);
        include(Widget.CPS,needle);
        include(Widget.COORDINATES,needle);
        for(Mod m:MODS)if(m!=Mod.CROSSHAIR)include(m,needle);
        for(Widget w:WIDGETS)if(w!=Widget.FPS&&w!=Widget.CPS&&w!=Widget.COORDINATES&&w.offered())include(w,needle);
        // Stable sorting preserves the curated browser order within each tier.
        if(!needle.isEmpty())results.sort(java.util.Comparator.comparingInt(entry->searchRank(entry,needle)));
    }
    private boolean inGroup(Object entry){return group.equals("All")||group.equals(entry instanceof Mod?((Mod)entry).group:"HUD");}
    private void include(Object entry,String needle){
        if(entry instanceof Mod&&!StudioConfig.available((Mod)entry))return;
        if(!inGroup(entry))return;
        if(needle.isEmpty()||searchRank(entry,needle)>=0)results.add(entry);
    }
    private int searchRank(Object entry,String needle){
        Mod m=entry instanceof Mod?(Mod)entry:null;
        String title=lower(title(entry));
        if(title.equals(needle))return 0;
        if(title.startsWith(needle))return 1;
        if(title.contains(needle))return 2;
        if(m==null&&lower(((Widget)entry).label).contains(needle))return 3;
        if(matchesAlias(entry,needle))return 3;
        return (title+" "+(m==null?"hud":lower(m.group))).contains(needle)?4:-1;
    }
    private static boolean matchesAlias(Object entry,String needle){
        if(needle.length()<2)return false;
        if(entry==Mod.HITBOX)return aliasPrefix(needle,"zombies","arrows","bows","projectiles","drops","hit boxes");
        if(entry==Mod.BLOCK_HIGHLIGHT)return aliasPrefix(needle,"block outline","selection","blockhighlight");
        if(entry==Mod.DAMAGE_TINT)return aliasPrefix(needle,"hurt color","hurt flash","damagetint");
        if(entry==Mod.GLINT_COLOR)return aliasPrefix(needle,"glint","enchant color","glintcolorizer");
        if(entry==Mod.TAB)return aliasPrefix(needle,"tab","tab list","tablist","playerlist");
        if(entry==Widget.COORDINATES)return aliasPrefix(needle,"coords","xyz","x y z");
        if(entry==Widget.EFFECTS||entry==Widget.POTIONS)return aliasPrefix(needle,"potions");
        if(entry==Widget.MEDIA)return aliasPrefix(needle,"music","spotify","song","now playing","youtube");
        if(entry==Mod.PARTY)return aliasPrefix(needle,"friends","group","invite");
        if(entry==Mod.PING)return aliasPrefix(needle,"marker","point","ping");
        if(entry==Mod.CENTERED_INVENTORY)return aliasPrefix(needle,"inventory","inv","center","centre","potion","effect");
        if(entry==Widget.SATURATION)return aliasPrefix(needle,"hunger","food","cheatbreaker","number");
        if(entry instanceof Widget&&((Widget)entry).ownText())return aliasPrefix(needle,"add text","another text","more text","own text","label");
        if(entry==Widget.REACH)return aliasPrefix(needle,"distance","range","blocks","hit");
        if(entry==Widget.HEALTH)return aliasPrefix(needle,"hp","hearts","life","number","decimals");
        if(entry==Mod.HUNGER_SATURATION)return aliasPrefix(needle,"saturation","food","appleskin","hunger bar");
        if(entry==Mod.CLIPS)return aliasPrefix(needle,"record","replay","video","capture","montage");
        if(entry==Mod.WORLD_COLOR)return aliasPrefix(needle,"color saturation","colour","saturation","grading","vibrance","filter","shader","gamma","preset","temperature");
        if(entry==Mod.NO_PARTICLES)return aliasPrefix(needle,"particles off","disable particles","hide particles","particles","explosions","fps");
        if(entry==Mod.NO_FOG)return aliasPrefix(needle,"fog off","disable fog","hide fog","fps");
        if(entry==Mod.CUSTOM_SKY)return aliasPrefix(needle,"sky","skybox","sky box","pack sky","skies");
        if(entry==Mod.BLOCKHIT_SOUND)return aliasPrefix(needle,"blockhit","block hit","ping","pling","sword block");
        if(entry==Mod.CLEAR_GLASS)return aliasPrefix(needle,"glass","invisible glass","transparent glass","clearglass");
        if(entry==Mod.OPTIFINE_CAPES)return aliasPrefix(needle,"optifine","of cape","capes");
        if(entry==Mod.TNT_TIMER)return aliasPrefix(needle,"fuse","countdown","explosion","timer","bomb");
        if(entry==Mod.TEAM_TAGGER)return aliasPrefix(needle,"teammates","team view","teamview","tag");
        if(entry==Mod.BLUR)return aliasPrefix(needle,"blur","motionblur");
        if(entry==Mod.ANIMATIONS)return aliasPrefix(needle,"blockhit","block hitting","block-hitting","swing while using","always swing","alwayswing","old animations");
        return false;
    }
    private static boolean aliasPrefix(String needle,String... terms){
        for(String term:terms)if(term.startsWith(needle))return true;
        return false;
    }
    private void paintMods(){
        float x=wx+28,y=wy+118;
        int chosen=Math.max(0,Arrays.asList(GROUPS).indexOf(group));
        chips("group",GROUPS,chosen,x,y,40,22,16,i->{group=GROUPS[i];tray.set(0);});
        field("search",search,wx+ww-28-356,wy+114,356,48,"search");
        if(!search.getText().isEmpty())ghost("clear","close","Clear",wx+ww-28-41,wy+121,34,18,Iron.MUTED,false,this::clearSearch);
        find();
        float cw=280,ch=176,gap=16;
        int count=results.size(),lines=(count+3)/4;
        int more=settings.size();
        float cards=count==0?0:lines*(ch+gap)-gap+(more==0?0:26),half=576,line=74;
        float top=open(tray,x,wy+186,1168,bottom()-wy-186,cards+(more==0?0:48+(more+1)/2*line)+8)+4;
        for(int i=0;i<count;i++){
            float cx=x+i%4*(cw+gap),cy=top+i/4*(ch+gap);
            card(results.get(i),cx,cy,cw,ch);
        }
        if(more>0){
            float hy=top+cards;
            if(seen(hy,40))Iron.text(settings.stream().allMatch(f->f.entry instanceof Page)?"Settings":"Settings inside mods",x+2,hy+18,24,Iron.BOLD,Iron.INK);
            for(int i=0;i<more;i++)setting(settings.get(i),x+i%2*(half+16),hy+48+i/2*line,half,line-8);
        }
        shut(rail());
        if(count==0&&more==0){
            Iron.center("No mod or setting called that",x,ww-56,wy+330,30,Iron.BOLD,Iron.INK);
            float w=wide("Show all mods");
            word("all","Show all mods",wx+(ww-w)/2,wy+366,46,false,()->{clearSearch();group="All";});
        }
    }
    private void setting(Found f,float x,float y,float w,float h){
        String key="find"+id(f.entry)+f.part+f.key;
        if(seen(y,h)){
            boolean on=on(f.entry),hot=over(x,y,w,h);
            forge.plate(key,x,y,w,h,14,true,3,0,false,hot);
            Iron.icon(id(f.entry),x+16,y+(h-40)/2,40,hot?Iron.LIT:Iron.IDLE);
            Iron.text(Iron.fit(f.title,w-170,22,Iron.BOLD),x+72,y+22,22,Iron.BOLD,hot?Iron.LIT:Iron.LABEL);
            Iron.text(Iron.fit("In "+title(f.entry)+(on?"":", which is off"),w-170,18,Iron.THIN),x+72,y+45,18,Iron.THIN,Iron.SOFT);
            Iron.icon("back",x+w-40,y+(h-20)/2,20,hot?Iron.LIT:Iron.DIM,180);
        }
        hit(key,x,y,w,h,()->show(f)).shape(14,true);
    }
    private void card(Object entry,float x,float y,float w,float h){
        String id=id(entry);
        boolean dead=entry instanceof Mod&&unavailable((Mod)entry),on=!dead&&on(entry);
        float gx=x+w-54,gy=y+4;
        if(seen(y-4,h+8)){
            boolean cog=over(gx,gy,50,50),hot=over(x,y,w,h),face=hot&&!cog;
            y+=face?forge.pressed(x,y,w,h)?1:-3*forge.heat("lift"+id,true):-3*forge.heat("lift"+id,false);
            forge.plate("card"+id,x,y,w,h,18,false,4,50,on,face||hot&&!forge.pressed(x,y,w,h));
            float ix=x+w/2-42,iy=y+(Look.theme()==Look.SUN?18:24);
            if(dead)Iron.icon(id,ix,iy,84,Iron.DEAD);else picture("card"+id,id,ix,iy,84,on,hot);
            shaded("card"+id,title(entry),x+10,w-20,y+(Look.theme()==Look.SUN?126:138),23,on,hot);
            forge.ghost("cog"+id,"gear",gx,y+4,50,27,hot?Iron.IDLE_HOT:Iron.COG,cog,true);
        }
        hit("card"+id,x,y,w,h,()->toggle(entry)).alt(()->show(entry,false)).shape(18,false);
        hit("cog"+id,gx,gy,50,50,()->show(entry,false)).alt(()->show(entry,false)).quiet();
    }

    // ---- options of one mod

    private int tone;
    private boolean longTag;
    private int particleGroup,itemGroup,vanillaGroup;
    private static final String[] VANILLA_LABELS={"Hotbar","All bars","XP / jump","Item name","Health","Armor","Hunger","Air","Mount","Action bar","Titles","Boss bar"};
    private static final String[] ITEM_LABELS={"Sword","Bow","Rod","Food / drink","Other"};
    private static final String[] PARTICLE_LABELS={"Crits","Potions","Blast","Smoke","Ambient","Flames","Portals","Water","Redstone","Fireworks","Hearts / notes","Debris"};
    private boolean preview(){return hudDetail!=null||detail==Mod.CROSSHAIR||detail==Mod.NAMETAGS;}
    private float previewHeight(){return (bottom()-wy-188-20)*.6f;}
    private void paintOptions(float x,float y,float ph){
        Mod m=detail;
        Widget w=hudDetail;
        Object entry=w==null?m:w;
        boolean dead=m!=null&&unavailable(m),on=!dead&&on(entry);
        String title=title(entry),from=detailFromHud?"HUD":"Mods";
        float bw=Iron.width(from,21,Iron.BOLD)+20+13+37,by=wy+114;
        boolean hot=over(x,by,bw,52);
        forge.key("back","",x,by,bw,52,21,false,hot);
        Iron.icon("back",x+16,by+16,20,hot?Iron.LIT:Iron.KEY);
        Iron.text(from,x+44,by+26,21,Iron.BOLD,hot?Iron.LIT:Iron.KEY);
        hit("back",x,by,bw,52,this::backFromDetail);
        Iron.text(title,x+bw+22,by+25,38,Iron.BOLD,Iron.INK);
        String help=m==null?"":dead?missing(m):m.help;
        float hx=x+bw+22+Iron.width(title,38,Iron.BOLD)+20,room=wx+ww-28-hx;
        if(!dead&&(m==null||m.fields.length>0)){
            boolean sure=resetting==entry&&System.nanoTime()-resetAt<4_000_000_000L;
            float rw0=Math.max(118,wide("Sure?"));
            room-=rw0+20;
            button("resetmod",sure?"Sure?":"Reset",wx+ww-28-rw0,by+3,rw0,46,21,sure,()->reset(entry,sure));
        }
        if(room>60){
            if(Iron.width(help,20,Iron.THIN)<=room)Iron.text(help,hx,by+27,20,Iron.THIN,Iron.SOFT);
            else Iron.lines(help,hx,by+15,room,20,24,Iron.THIN,Iron.SOFT,2);
        }
        float py=y,left=bottom()-y;
        if(preview()){paintPreview(x,y,360,ph);py=y+ph+20;left-=ph+20;}
        boolean over=over(x,py,360,left);
        forge.plate("power",x,py,360,left,22,false,5,0,on,over);
        boolean solo=!preview();
        float icon=solo?190:Math.min(110,left-70),words=solo?36:30,block=icon+(solo?26:14)+words,iy=py+(left-block)/2;
        if(dead)Iron.icon(id(entry),x+180-icon/2,iy,icon,Iron.DEAD);else picture("power",id(entry),x+180-icon/2,iy,icon,on,over);
        shaded("power",dead?"Not here":on?"On":"Off",x+20,320,iy+block-words/2,words,on,over);
        hit("power",x,py,360,left,()->toggle(entry)).shape(22,false);

        List<Row> list=new ArrayList<>();
        if(m!=null)modRows(m,list);else widgetRows(w,list);
        float rx=x+384,rw=784;
        if(list.isEmpty()){Iron.text("Nothing to set here. It is on or off.",rx+14,y+30,22,Iron.THIN,Iron.SOFT);return;}
        float tall=height(list,rw)+8;
        if(jump!=null){
            float at=aimed(list,rw);
            jump=null;
            if(at>=0)options.set(Math.max(0,Math.min(tall-(bottom()-y),at-120)));
        }
        float top=open(options,rx,y,rw,bottom()-y,tall)+4;
        paint(list,rx,top,rw);
        shut(rail());
    }
    private void paintPreview(float x,float y,float w,float h){
        boolean live=tone==0&&world();
        if(!live){
            Iron.iron(Iron.SLOT,x,y,w,h,22,false,0,.2f);
            if(tone==2){Iron.fill(x+12,y+12,w-24,h-24,Iron.PAPER);Iron.flush();}
        }
        boolean cross=detail==Mod.CROSSHAIR,tags=detail==Mod.NAMETAGS;
        live(x+3,y+3,w-6,h-6,()->{
            float gw=(w-20)*gui,gh=(h-20)*gui;
            if(cross){
                float fit=Math.min(1,Math.min(gw,gh)/46f);
                GL11.glScalef(fit,fit,1);
                Crosshairs.draw(0,0);
            }else if(tags){
                String name=longTag?"§7[§cG§7] §rGorePlayer_123":"GorePlayer";
                int tw=textRenderer.getWidth(name),px=Mod.NAMETAGS.get(8),size=Mod.NAMETAGS.get(3);
                boolean logo=Mod.NAMETAGS.get(11)!=0;
                int badge=logo?size+1:0;
                float fit=Math.min(1.65f,Math.min(gw/(1.8f*(tw+2*px+badge)),gh/92));
                GL11.glScalef(fit,fit,1);
                GL11.glTranslatef(0,-NameplateStyle.height(),0);
                GL11.glScalef(NameplateStyle.scale(),NameplateStyle.scale(),1);
                int left=(badge-tw)/2;
                NameplateStyle.sample(textRenderer,name,left,-4);
                if(logo)drawLogo(left-px-badge,-size/2,size);
            }else{
                String value=sample(hudDetail);
                Layout style=StudioConfig.layout(hudDetail);
                int a=widgetWidth(hudDetail,style,value),b=widgetHeight(hudDetail,style,value);
                // Preserve relative size across changes until this widget outgrows the pane.
                float fit=Math.min(1,Math.min(gw/Math.max(1,a),(gh-120*gui)/Math.max(1,b)));
                GL11.glScalef(fit,fit,1);
                drawHud(hudDetail,value,-a/2,-b/2);
            }
        });
        if(live)Iron.iron(Iron.RIM,x,y,w,h,22,false,0,.2f);
        float ky=y+h-58;
        if(world())word("tone",tone==0?"World":tone==1?"Dark":"Light",x+14,ky,44,false,()->tone=(tone+1)%3);
        String act=tags?longTag?"Short name":"Show prefix":cross?"Edit pixels":"Move on HUD";
        if(!world()&&!cross&&!tags)return;
        word("act",act,x+w-14-wide(act),ky,44,false,()->{
            if(tags)longTag=!longTag;
            else if(cross)minecraft.openScreen(new CrosshairCanvas(this));
            else{Widget chosen=hudDetail;boolean hud=detailFromHud;open(Page.HUD);back=widget=chosen;detailFromHud=hud;}
        });
    }
    private void drawLogo(int x,int y,int size){
        Identifier logo=PortArt.LOGO.resolve();
        if(logo==null)return;
        minecraft.getTextureManager().bind(logo);
        LegacyGuiGl.enableTexture();
        LegacyGuiGl.enableBlend();
        LegacyGuiGl.disableAlphaTest();
        LegacyGuiGl.blendFuncSeparate(770,771,1,0);
        LegacyGuiGl.color4f(1,1,1,1);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0,1);GL11.glVertex2f(x,y+size);
        GL11.glTexCoord2f(1,1);GL11.glVertex2f(x+size,y+size);
        GL11.glTexCoord2f(1,0);GL11.glVertex2f(x+size,y);
        GL11.glTexCoord2f(0,0);GL11.glVertex2f(x,y);
        GL11.glEnd();
        LegacyGuiGl.enableAlphaTest();
        LegacyGuiGl.disableBlend();
    }
    /** The mod or widget whose Reset was pressed once, and when. */
    private Object resetting;
    private long resetAt;
    private void reset(Object entry,boolean sure){
        if(!sure){resetting=entry;resetAt=System.nanoTime();return;}
        resetting=null;
        pickNothing();type(null);caption=null;captionOwner=null;
        if(entry instanceof Mod){
            ((Mod)entry).reset();
            if(entry==Mod.RAW)StudioInput.applyRaw();
        }else StudioConfig.layout((Widget)entry).reset((Widget)entry);
        if(StudioConfig.save())say(title(entry)+" is back to normal.");
    }
    private void modRows(Mod m,List<Row> list){
        if(m==Mod.CHUNK_FADE&&!unavailable(m))list.add(off("restart","Changes need a restart","Restart Minecraft after you switch it.",""));
        if(m==Mod.PARTICLE_STYLE||m==Mod.ITEM_POSE||m==Mod.VANILLA_HUD){groupRows(m,list);return;}
        if(m==Mod.CROSSHAIR)list.add(shapes());
        if(m==Mod.WORLD_COLOR&&!unavailable(m))list.add(looks());
        for(StudioConfig.Field field:m.fields){
            if(m==Mod.OVERLAYS&&field==m.fields[8])continue; // now the standalone Vignette mod
            if(m==Mod.CROSSHAIR&&field==m.fields[0])continue;
            if(m==Mod.ANIMATIONS&&StudioConfig.reserved(field))continue; // this game draws these poses itself
            fieldRow(m,field,list);
        }
        StudioInput.Action binding=m==Mod.ZOOM?StudioInput.Action.ZOOM:m==Mod.FREELOOK?StudioInput.Action.LOOK:
            m==Mod.WAYPOINTS?StudioInput.Action.WAYPOINT:m==Mod.CHAT?StudioInput.Action.TOGGLE_CHAT:
            m==Mod.BOARD?StudioInput.Action.TOGGLE_SCOREBOARD:m==Mod.PARTY?StudioInput.Action.PARTY:
            m==Mod.PING?StudioInput.Action.PING:m==Mod.CLIPS?StudioInput.Action.CLIP:m==Mod.TEAM_TAGGER?StudioInput.Action.MARK:null;
        if(binding!=null)list.add(bindRow(binding));
        if(m==Mod.ZOOM)list.add(bindRow(StudioInput.Action.SECOND_ZOOM));
        if(m==Mod.TIME){list.add(bindRow(StudioInput.Action.EARLIER));list.add(bindRow(StudioInput.Action.LATER));}
        if(m==Mod.CHAT)list.add(keys("chatoptions","Minecraft chat options","",120,new Key("Open",false,()->minecraft.openScreen(new ChatOptionsScreen(this,minecraft.options)))));
        if(m==Mod.CLIPS){
            list.add(bindRow(StudioInput.Action.RECORD));
            list.add(bindRow(StudioInput.Action.PAUSE_RECORD));
            list.add(bindRow(StudioInput.Action.MARK_MOMENT));
            list.add(keys("clips","Your clips","Watch, cut and make videos.",120,new Key("Open",false,()->minecraft.openScreen(new ClipListScreen(this)))));
        }
        if(m==Mod.HUNGER_SATURATION){
            boolean on=HudProfiles.get().enabled(Widget.SATURATION);
            list.add(keys("number","Saturation number","Shows it as a number you can put anywhere.",120,new Key(on?"Options":"Add to HUD",false,()->{
                if(!on){
                    Layout l=StudioConfig.layout(Widget.SATURATION);
                    if(l.format==0)edit(l,()->l.format=3);
                    attempt(()->HudProfiles.get().toggle(Widget.SATURATION));
                }
                show(Widget.SATURATION,false);
            })));
        }
        if(m==Mod.PARTY||m==Mod.TEAM_TAGGER||m==Mod.WAYPOINTS){
            Page next=m==Mod.PARTY?Page.PARTY:m==Mod.TEAM_TAGGER?Page.TEAM:Page.WAYPOINTS;
            list.add(keys("manage",m==Mod.PARTY?"Your party":m==Mod.TEAM_TAGGER?"Marked players":"Saved waypoints","",120,new Key("Open",false,()->open(next))));
        }
    }
    private Row looks(){
        String[] names=dev.goreclient.port1710.studio.WorldColor.LOOKS;
        return new Row("looks","",null){
            @Override float height(float w){return names.length/4*54+14;}
            @Override void paint(float x,float y,float w,float h,boolean see){
                float cw=(w-24)/4;
                int now=dev.goreclient.port1710.studio.WorldColor.look();
                for(int i=0;i<names.length;i++){
                    int one=i;
                    button("look"+i,names[i],x+i%4*(cw+8),y+i/4*54,cw,46,21,i==now,()->{pickNothing();dev.goreclient.port1710.studio.WorldColor.look(one);StudioConfig.save();});
                }
            }
        };
    }
    private Row shapes(){
        return new Row("shapes","",null){
            @Override float height(float w){return 102;}
            @Override void paint(float x,float y,float w,float h,boolean see){
                int n=Crosshairs.NAMES.length,now=Crosshairs.presetRow(Mod.CROSSHAIR.get(0));
                float cw=(w-10*(n-1))/n;
                for(int i=0;i<n;i++){
                    float cx=x+i*(cw+10);
                    int row=i;
                    if(see){
                        boolean hot=over(cx,y,cw,86);
                        forge.plate("shape"+i,cx,y,cw,86,18,true,3,0,i==now,hot);
                        float ox=Math.round((cx+cw/2-22.5f)*u)/u,oy=Math.round((y+43-22.5f)*u)/u;
                        for(int py=-7;py<=7;py++)for(int px=-7;px<=7;px++){
                            int from=px;
                            while(px<=7&&Crosshairs.sample(row,px,py))px++;
                            if(px>from)Iron.fill(ox+(from+7)*3,oy+(py+7)*3,(px-from)*3,3,forge.words("shape"+i,i==now,hot,Iron.PALE));
                        }
                        if(hot||at("shape"+i))forge.tip(Crosshairs.NAMES[i],cx+cw/2,y+92,wx+8,wx+ww-8);
                    }
                    hit("shape"+i,cx,y,cw,86,()->{Mod.CROSSHAIR.fields[0].value=Crosshairs.presetId(row);StudioConfig.save();}).shape(18,true);
                }
            }
        };
    }
    private void groupRows(Mod m,List<Row> list){
        boolean particles=m==Mod.PARTICLE_STYLE,vanilla=m==Mod.VANILLA_HUD;
        String[] labels=particles?PARTICLE_LABELS:vanilla?VANILLA_LABELS:ITEM_LABELS;
        if(particles)list.add(toggle("noparticles","All particles off","",Mod.NO_PARTICLES.enabled,()->{Mod.NO_PARTICLES.enabled=!Mod.NO_PARTICLES.enabled;StudioConfig.save();}));
        int selected=particles?particleGroup:vanilla?vanillaGroup:itemGroup,controls=vanilla?VanillaHudLayout.STRIDE:5;
        list.add(new Row("groups","",null){
            final int across=labels.length==5?5:4;
            @Override float height(float w){return (labels.length-(vanilla?1:0)+across-1)/across*54+14;}
            @Override void paint(float x,float y,float w,float h,boolean see){
                float cw=(w-8*(across-1))/across;
                for(int i=0;i<labels.length;i++){
                    if(vanilla&&i==VanillaHudLayout.TITLE)continue; // this game has no titles
                    int one=i,cell=vanilla&&i>VanillaHudLayout.TITLE?i-1:i;
                    button("group:"+m.name()+i,labels[i],x+cell%across*(cw+8),y+cell/across*54,cw,46,21,i==selected,()->{
                        pickNothing();
                        if(particles)particleGroup=one;else if(vanilla)vanillaGroup=one;else itemGroup=one;
                    });
                }
            }
        });
        int start,count,extra=-1;
        if(particles){
            extra=selected;start=ParticleStyle.COUNT+selected*4;count=4;
            StudioConfig.Field amount=m.fields[selected];
            list.add(slider(key(m,amount),amount.title,"",amount.low,amount.high,amount.step,amount.value,amount.value+"%",v->amount.value=v));
            for(int i=0;i<4;i++){
                StudioConfig.Field field=m.fields[start+i];
                if(i==3&&m.get(start+2)==0)list.add(off(key(m,field),field.title,"Turn on Custom tint first.","Original"));
                else fieldRow(m,field,list);
            }
        }else{
            start=selected*controls;count=controls;
            for(int i=0;i<controls;i++)fieldRow(m,m.fields[start+i],list);
            if(vanilla&&selected>=VanillaHudLayout.HEALTH&&selected<=VanillaHudLayout.MOUNT){
                extra=VanillaHudLayout.COUNT*VanillaHudLayout.STRIDE+selected-VanillaHudLayout.HEALTH;
                fieldRow(m,m.fields[extra],list);
            }
            if(vanilla)list.add(keys("drag","Position","",120,new Key("Drag on HUD",false,()->minecraft.openScreen(new VanillaPlacementScreen(this,selected,labels[selected])))));
        }
        int also=extra;
        list.add(keys("reset",labels[selected],"",120,new Key("Reset group",false,()->{
            pickNothing();
            for(int i=start;i<start+count;i++)m.fields[i].value=m.fields[i].initial;
            if(also>=0)m.fields[also].value=m.fields[also].initial;
            StudioConfig.save();
        })));
    }
    private static String key(Mod m,StudioConfig.Field f){
        for(int i=0;i<m.fields.length;i++)if(m.fields[i]==f)return "f:"+m.name()+":"+i;
        return "f:"+m.name()+":"+f.title;
    }
    // Mirrors the shape branches in Crosshairs.pixel; saved values remain
    // intact when the current preset does not use a particular parameter.
    private boolean crosshairUses(StudioConfig.Field f){
        int preset=Mod.CROSSHAIR.get(0);
        if(f==Mod.CROSSHAIR.fields[1])return preset!=1&&preset!=21;
        if(f==Mod.CROSSHAIR.fields[2])return preset!=21;
        if(f==Mod.CROSSHAIR.fields[3]){
            switch(preset){
                case 1:case 2:case 3:case 8:case 9:case 12:case 15:case 18:case 20:case 21:case 22:return false;
                default:return true;
            }
        }
        return true;
    }
    private void fieldRow(Mod mod,StudioConfig.Field f,List<Row> list){
        String key=key(mod,f),help="";
        // A disabled control has no hit or keyboard target. Keep its saved value.
        if(unavailable(mod)){list.add(off(key,f.title,"","Not here"));return;}
        if(mod==Mod.ANIMATIONS&&f==mod.fields[9])help="Show swings during miss delay. Only you see it.";
        if(mod==Mod.HITBOX&&f==mod.fields[17]||mod==Mod.TAB&&(f==mod.fields[5]||f==mod.fields[6]||f==mod.fields[7])){list.add(off(key,f.title,"","Not in 1.7"));return;}
        if(mod==Mod.CROSSHAIR&&mod.get(6)==0&&(f==mod.fields[9]||f==mod.fields[10]||f==mod.fields[11])){list.add(off(key,f.title,"Turn on Outline first.","Off"));return;}
        if(mod==Mod.CROSSHAIR&&mod.get(12)==0&&(f==mod.fields[13]||f==mod.fields[14]||f==mod.fields[15])){list.add(off(key,f.title,"Turn on Target colors first.","Off"));return;}
        if(mod==Mod.CHAT&&f==mod.fields[7]&&mod.get(6)==0){list.add(off(key,f.title,"Turn on Group repeats first.","Off"));return;}
        if(mod==Mod.TAB&&f==mod.fields[3]&&mod.get(4)==0){list.add(off(key,f.title,"Turn on Show ping first.","Off"));return;}
        if(mod==Mod.GLINT_COLOR&&(f==mod.fields[4]||f==mod.fields[5])&&mod.get(2)==0){list.add(off(key,f.title,"Turn on Items first.","Off"));return;}
        if(mod==Mod.GLINT_COLOR&&f==mod.fields[5]&&mod.get(4)==0){list.add(off(key,f.title,"Turn on Split item strokes first.","Linked"));return;}
        if(mod==Mod.CROSSHAIR&&!crosshairUses(f)){list.add(off(key,f.title,"This shape does not use it.",""+f.value));return;}
        if(mod==Mod.CHAT&&f==mod.fields[8]&&mod.get(StudioConfig.CHAT_INFINITE)!=0){list.add(off(key,f.title,"Turn off Infinite Chat to use this limit.","Extended"));return;}
        if(mod==Mod.CHAT&&f==mod.fields[StudioConfig.CHAT_INFINITE])help="Up to 5,000 messages this session.";
        if(f.color){
            boolean waypoint=mod==Mod.WAYPOINTS;
            if(mod==Mod.CROSSHAIR&&f==mod.fields[5]&&mod.get(8)==1)help="Used when vanilla blending is off";
            if(f.title.equals("Base text"))help="White keeps original colors";
            color(list,key,waypoint?"New color":f.title,waypoint?"Default for new waypoints":help,f.value,v->f.value=v);
            return;
        }
        if(mod==Mod.TNT_TIMER&&f==mod.fields[0]){list.add(pick(key,"Show as",new String[]{"Seconds","Ticks"},f));return;}
        if(mod==Mod.TNT_TIMER&&f==mod.fields[1]&&mod.get(0)!=0){list.add(off(key,f.title,"Only used with seconds.",""+f.value));return;}
        if(mod==Mod.HUNGER_SATURATION&&f==mod.fields[0])help="Food in your hand blinks on the bar: what it would fill.";
        if(mod==Mod.BLOCKHIT_SOUND&&f==mod.fields[0]){list.add(pick(key,"Sound",dev.goreclient.port1710.studio.BlockhitSound.NAMES,f));return;}
        if(mod==Mod.CLIPS){
            if(f==mod.fields[1])help="Other people's messages can be seen in your videos then.";
            if(f==mod.fields[2])help="Listens the whole time you are in a world. It stays on this PC, inside your clips.";
            if(f==mod.fields[5])help="How long after a good moment a clip that saves itself goes on.";
            if(f==mod.fields[6])help="Empties the bin first, then deletes the oldest clips. Favorites stay.";
            if(f==mod.fields[7])help="A recording does not end when you change the server. The parts become one project.";
        }
        if(mod==Mod.CLEAR_GLASS&&f==mod.fields[2])help="For the kinds that are on above.";
        if(mod==Mod.TNT_TIMER&&f==mod.fields[6])help="For servers with their own fuse. Normal is 80 ticks.";
        if(f.low==0&&f.high==1){
            list.add(toggle(key,f.title,help,f.value!=0,()->{
                f.value=1-f.value;
                if(mod==Mod.RAW)StudioInput.applyRaw();
                StudioConfig.save();
            }));
            return;
        }
        if(mod==Mod.TIME&&f==mod.fields[1]){list.add(pick(key,"Clock mode",new String[]{"Fixed","Cycle","Local"},f));return;}
        if(mod==Mod.CLIPS&&f==mod.fields[3]){list.add(choice(key,f.title,"Kills, beds and combos. Offer tells you the key, Save keeps a clip by itself.",new String[]{"Off","Mark","Offer","Save"},f.value,v->{f.value=v;StudioConfig.save();}));return;}
        if(mod==Mod.BLUR&&f.title.equals("Type")){list.add(pick(key,"Type",new String[]{"Trail","Camera","Both"},f));return;}
        list.add(slider(key,f.title,help,f.low,f.high,f.step,f.value,shown(mod,f),v->f.value=v));
    }
    private Row pick(String key,String title,String[] names,StudioConfig.Field f){
        return choice(key,title,"",names,f.value,v->{f.value=v;StudioConfig.save();});
    }
    private static String shown(Mod mod,StudioConfig.Field f){
        String t=f.title,unit="%";
        if(t.equals("Line width")||t.equals("Gore logo size")||t.equals("Tag height")||t.endsWith("padding")||t.equals("Corner radius")
            ||t.equals("Outer width")||t.equals("Outline width")||mod==Mod.VANILLA_HUD&&t.startsWith("Offset"))unit=" px";
        else if(t.equals("Message lifetime")||mod==Mod.CHAT&&f==mod.fields[7])unit=" s";
        else if(t.equals("Zoom in")||t.equals("Zoom out")||t.equals("Fade duration"))unit=" ms";
        else if(t.equals("Zoom level")||t.equals("Second level")||t.equals("Wheel step"))unit="x";
        else if(t.equals("Base tilt")||t.equals("Hue rotation")||t.equals("Roll"))unit="°";
        else if(mod==Mod.CLIPS){if(f==mod.fields[6]&&f.value==0)return "No limit";unit=f==mod.fields[6]?" GB":f==mod.fields[4]?"":" s";}
        else if(t.equals("Adjust fuse"))unit=" ticks";
        else if(t.equals("Distance"))unit=" blocks";
        else if(t.equals("Decimals"))unit="";
        else if(t.equals("Expansion"))unit="‰";
        else if(t.equals("Pulse speed"))unit=" ×";
        else if(t.equals("Base FOV")||t.startsWith("Offset")||t.equals("Intensity")||mod==Mod.CHAT&&f==mod.fields[8]
            ||mod==Mod.TIME&&f!=mod.fields[3]||mod==Mod.CROSSHAIR&&!t.equals("Opacity")&&!t.equals("Outline opacity"))unit="";
        if(mod==Mod.BLUR)return Math.round(f.value/1.8f)+"%";
        return f.value==0&&t.equals("Wheel step")?"Off":f.value+unit;
    }

    // ---- options of a widget

    private Layout captionOwner,styleCopy;
    private boolean copiedText;
    private StudioTextInput caption;
    private void edit(Layout l,Runnable change){change.run();l.revision++;StudioConfig.save();}
    private Row caption(Layout l,boolean divider){
        if(caption==null||captionOwner!=l){
            captionOwner=l;
            caption=new StudioTextInput(divider?12:64,divider?"Your own":"Type your text");
            caption.setText(l.caption);
            caption.changed=()->{l.caption=caption.getText();l.revision++;if(hudDetail!=null)nextSample[hudDetail.ordinal()]=0;};
            caption.enter=()->{StudioConfig.save();type(null);};
        }
        return line("caption",divider?"Custom gap":"Text",divider?"Used instead of the divider":"",divider?240:400,caption);
    }
    private void widgetRows(Widget w,List<Row> list){
        Layout l=StudioConfig.layout(w);
        String k="w:"+w.name()+":";
        list.add(slider(k+"scale","Scale","",50,250,5,l.scale,l.scale+"%",v->{l.scale=v;l.revision++;}));
        color(list,k+"color","Text color","",l.color,v->{l.color=v;l.revision++;});
        list.add(toggle(k+"shadow","Text shadow","",l.shadow,()->edit(l,()->l.shadow=!l.shadow)));
        list.add(slider(k+"back","Background","",0,100,5,l.background,l.background+"%",v->{l.background=v;l.revision++;}));
        if(w.ownText())list.add(caption(l,false));
        if(w==Widget.CLOCK||w==Widget.GAME_CLOCK)list.add(toggle(k+"12","12-hour clock","",(l.format&1)!=0,()->edit(l,()->l.format^=1)));
        if(w==Widget.CLOCK)list.add(toggle(k+"sec","Show seconds","",(l.format&2)!=0,()->edit(l,()->l.format^=2)));
        if(w==Widget.SESSION)list.add(toggle(k+"sec","Show seconds","",l.format==0,()->edit(l,()->l.format^=1)));
        if(w==Widget.CPS){
            list.add(choice(k+"side","Clicks","",new String[]{"Both","Left","Right"},l.format%3,v->edit(l,()->l.format=v+(l.format>=3?3:0))));
            list.add(toggle(k+"num","Numbers only","",l.format>=3,()->edit(l,()->l.format=(l.format+3)%6)));
            list.add(slider(k+"idle","Hide after idle","",0,30,1,l.hideSeconds,l.hideSeconds==0?"Off":l.hideSeconds+" s",v->{l.hideSeconds=v;l.revision++;}));
            if(l.format%3==0){
                list.add(choice(k+"gap","Divider","",new String[]{"|","/",":","Gap"},l.caption.isEmpty()?l.divider:-1,
                    v->edit(l,()->{l.divider=v;l.caption="";caption=null;})));
                list.add(caption(l,true));
            }
        }
        if(w==Widget.ARMOR||w==Widget.SATURATION||w==Widget.EFFECTS){
            String[] names=w==Widget.ARMOR?new String[]{"Durability","Percent","Both"}:
                w==Widget.SATURATION?new String[]{"Value","Bars","Both","Number only"}:new String[]{"Timed","Names"};
            list.add(choice(k+"format","Format","",names,names.length>2?l.format:l.format==1?1:0,v->edit(l,()->l.format=v)));
        }
        for(Control c:HudOptions.menu(w)){
            if(c==Control.HP_DECIMALS&&!l.options.on(Control.HP_SHOW_DECIMALS))continue;
            if((c==Control.SAT_DECIMALS||c==Control.SAT_ZEROS)&&l.format!=3)continue; // the other formats always show one
            if(c==Control.SAT_ZEROS&&!l.options.on(Control.SAT_DECIMALS))continue;
            if(c.ordinal()>=Control.SAT_EMPTY.ordinal()&&c.ordinal()<=Control.SAT_HIGHEST.ordinal()&&!l.options.on(Control.SAT_COLORS))continue;
            controlRow(k+c.name(),l,c,list);
        }
        boolean text=w!=Widget.KEYSTROKES&&w!=Widget.COMPASS&&w!=Widget.MEDIA;
        Key copy=new Key("Copy",false,()->{
            styleCopy=new Layout();copiedText=text;styleCopy.copyStyle(l,text);
            say("Style copied. Open another widget and press Paste.");
        });
        Key paste=new Key("Paste",false,()->{
            l.copyStyle(styleCopy,text&&copiedText);
            if(StudioConfig.save())say("Style put on "+widgetName(w)+".");
        });
        list.add(styleCopy==null?keys(k+"style","Style","",100,copy):keys(k+"style","Style","",100,copy,paste));
    }
    private void controlRow(String key,Layout l,Control c,List<Row> list){
        int value=l.options.get(c);
        IntConsumer set=n->edit(l,()->l.options.set(c,n)),live=n->{l.options.set(c,n);l.revision++;};
        if(PinnedItems.slot(c)){
            list.add(keys(key,value==0?c.title:PinnedItems.name(value),"",80,
                new Key("Held",false,()->{
                    int item=minecraft.player==null?0:PinnedItems.key(minecraft.player.getItemInHand());
                    if(item==0)say("Hold an item to pin it.");
                    else if(PinnedItems.taken(l.options,c,item))say("That item is already pinned.");
                    else set.accept(item);
                }),
                new Key("Next",false,()->{
                    int next=PinnedItems.next(minecraft,l.options,c);
                    if(next==0)say("No other items in your inventory.");else set.accept(next);
                }),
                new Key("Clear",false,()->set.accept(0))));
        }else if(c.color)color(list,key,c.title,"",value,live);
        else if(c.choices.length>0)list.add(choice(key,c.title,"",c.choices,value,set));
        else if(c.low==0&&c.high==1)list.add(toggle(key,c.title,"",value!=0,()->set.accept(1-value)));
        else list.add(slider(key,c.title,"",c.low,c.high,c==Control.RATE?50:c==Control.FADE?10:1,value,value+(c.unit==null?"%":c.unit),live));
    }

    // ---- the HUD itself

    private Widget widget,back;
    private final HudSnap snapX=new HudSnap(),snapY=new HudSnap();
    private final String[] samples=new String[WIDGETS.length];
    private final Layout[] sampledStyle=new Layout[WIDGETS.length];
    private final int[] sampledFormat=new int[WIDGETS.length],widths=new int[WIDGETS.length],heights=new int[WIDGETS.length];
    private final long[] nextSample=new long[WIDGETS.length];
    private String sample(Widget w){
        Entity camera=minecraft.camera;
        int i=w.ordinal();
        Layout style=StudioConfig.layout(w);
        if(sampledStyle[i]!=style||sampledFormat[i]!=style.format||now>=nextSample[i]){
            samples[i]=camera!=null&&minecraft.world!=null?HudOverlay.label(w,minecraft,camera,now):"";
            sampledStyle[i]=style;sampledFormat[i]=style.format;nextSample[i]=now+100_000_000L;
        }
        String value=samples[i];
        return value.isEmpty()?w.label:value;
    }
    // Keep editor geometry aligned with the two existing gameplay HUD paths.
    private int widgetWidth(Widget w,Layout l,String value){
        return HudOverlay.compactText(w,l,value)?textRenderer.getWidth(value):(int)(HudOverlay.widgetWidth(textRenderer,w,value)*(l.scale/100f));
    }
    private int widgetHeight(Widget w,Layout l,String value){
        return HudOverlay.compactText(w,l,value)?10:(int)(HudOverlay.widgetHeight(w,value)*(l.scale/100f));
    }
    private void measureWidget(Widget w){
        Layout l=StudioConfig.layout(w);
        String value=sample(w);
        widths[w.ordinal()]=widgetWidth(w,l,value);heights[w.ordinal()]=widgetHeight(w,l,value);
    }
    private void drawHud(Widget w,String value,int x,int y){
        if(HudOverlay.compactText(w,StudioConfig.layout(w),value))textRenderer.drawWithShadow(value,x,y,0xffeaf1f7);
        else HudOverlay.drawWidgetAt(minecraft,textRenderer,w,value,x,y,1f);
    }
    private static void put(Layout l,int x,int y){l.anchor(x,y);}
    /** Moves a widget. It sticks to the edges and the middle of the screen, lines up with other widgets and docks next to them.
        Alt lets it move freely. */
    private final class Move implements Drag {
        final Widget w;
        final int startX,startY;
        float fromX=Float.NaN,fromY;
        boolean moved;
        Move(Widget w,int x,int y){this.w=w;startX=x;startY=y;}
        @Override public void to(float x,float y){
            if(Float.isNaN(fromX)){fromX=x;fromY=y;widget=w;if(back!=w)back=null;}
            moved|=Math.abs(x-fromX)*gui>=1||Math.abs(y-fromY)*gui>=1;
            if(!moved)return; // Choosing a widget must never change its position.
            boolean free=Keyboard.isKeyDown(Keyboard.KEY_LMENU)||Keyboard.isKeyDown(Keyboard.KEY_RMENU);
            int i=w.ordinal();
            snapX.reset(startX+Math.round((x-fromX)*gui),widths[i],width,free);
            snapY.reset(startY+Math.round((y-fromY)*gui),heights[i],height,free);
            if(!free)for(Widget peer:WIDGETS){
                if(peer==w||!HudProfiles.get().enabled(peer))continue;
                Layout l=StudioConfig.layout(peer);
                int n=peer.ordinal(),px=HudSnap.clamp(l.x,widths[n],width),py=HudSnap.clamp(l.y,heights[n],height);
                int across=HudSnap.apart(snapX.requested,widths[i],px,widths[n]),down=HudSnap.apart(snapY.requested,heights[i],py,heights[n]);
                boolean near=across<=12&&down<=12;
                snapX.align(px,widths[n],n,near);snapY.align(py,heights[n],n,near);
                // Beside it only when they stand in one row, under it only when they stand in one column.
                if(down<=HudSnap.NEAR)snapX.beside(px,widths[n],n);
                if(across<=HudSnap.NEAR)snapY.beside(py,heights[n],n);
            }
            put(StudioConfig.layout(w),snapX.position,snapY.position);
        }
        @Override public void end(){moving=null;if(moved)StudioConfig.save();}
    }
    private Move moving;
    private final dev.goreclient.port1710.hud.HudDefaultPlacement autoSlots=new dev.goreclient.port1710.hud.HudDefaultPlacement(WIDGETS.length);
    private void paintHud(){
        HudProfiles profiles=HudProfiles.get();
        List<Widget> shown=new ArrayList<>();
        boolean settle=!dragging();
        if(settle)autoSlots.begin(width,height);
        for(Widget w:WIDGETS)if(profiles.enabled(w)||w==widget){
            measureWidget(w);shown.add(w);
            if(settle)autoSlots.add(StudioConfig.layout(w),widths[w.ordinal()],heights[w.ordinal()]);
        }
        if(settle)autoSlots.arrange();
        Iron.pause();
        GL11.glPushMatrix();
        try{
            for(Widget w:shown){
                Layout l=StudioConfig.layout(w);
                int i=w.ordinal();
                drawHud(w,samples[i].isEmpty()?w.label:samples[i],HudSnap.clamp(l.x,widths[i],width),HudSnap.clamp(l.y,heights[i],height));
            }
        }finally{GL11.glPopMatrix();Iron.resume();}
        Move move=moving;
        if(move!=null&&move.moved){
            guide(snapX,snapY.position,heights[move.w.ordinal()],true);
            guide(snapY,snapX.position,widths[move.w.ordinal()],false);
        }
        List<float[]> boxes=new ArrayList<>();
        float[] mine=null;
        for(Widget w:shown){
            Layout l=StudioConfig.layout(w);
            int i=w.ordinal(),ax=HudSnap.clamp(l.x,widths[i],width),ay=HudSnap.clamp(l.y,heights[i],height);
            float x=ax/gui-9,y=ay/gui-9,ww=widths[i]/gui+18,hh=heights[i]/gui+18;
            float[] box={x,y,ww,hh};
            boxes.add(box);
            String key="widget"+w.name();
            boolean chosen=w==widget,hot=over(x,y,ww,hh);
            if(chosen){mine=box;Iron.frame(x,y,ww,hh,3,Iron.WIRE);}
            else if(move!=null&&move.moved&&(snapX.peer==i||snapY.peer==i))Iron.frame(x,y,ww,hh,2,Iron.WIRE&0xffffff|0xb3000000);
            else corners(x,y,ww,hh,hot?Iron.LIT:Iron.INK&0xffffff|0x66000000);
            hit(key,x,y,ww,hh,null).alt(()->show(w,true)).drag(new Drag(){
                Move real;
                @Override public void to(float a,float b){
                    if(real==null)moving=real=new Move(w,ax,ay);
                    real.to(a,b);
                }
                @Override public void end(){if(real!=null)real.end();}
            }).shape(0,true);
        }
        if(dragging())return;
        dock(boxes);
        if(widget!=null&&mine!=null)tools(widget,mine[0],mine[1],mine[2],mine[3]);
    }
    /** The line a moved widget stands on: across the screen for the screen, else only from one widget to the other. */
    private void guide(HudSnap axis,int start,int size,boolean upright){
        if(axis.guide<0)return;
        float at=axis.guide/gui,from=0,to=upright?H:W;
        if(axis.peer>=0){
            Layout l=StudioConfig.layout(WIDGETS[axis.peer]);
            int length=upright?heights[axis.peer]:widths[axis.peer],p=HudSnap.clamp(upright?l.y:l.x,length,upright?height:width);
            from=Math.min(start,p)/gui-9;to=Math.max(start+size,p+length)/gui+9;
        }
        if(upright)Iron.fill(at,from,2,to-from,Iron.WIRE);
        else Iron.fill(from,at,to-from,2,Iron.WIRE);
    }
    private static void corners(float x,float y,float w,float h,int color){
        float n=Math.min(13,Math.min(w,h)/3),r=x+w,b=y+h;
        Iron.fill(x,y,n,2,color);Iron.fill(x,y+2,2,n-2,color);Iron.fill(r-n,y,n,2,color);Iron.fill(r-2,y+2,2,n-2,color);
        Iron.fill(x,b-2,n,2,color);Iron.fill(x,b-n,2,n-2,color);Iron.fill(r-n,b-2,n,2,color);Iron.fill(r-2,b-n,2,n-2,color);
    }
    private static boolean free(List<float[]> boxes,float x,float y,float w,float h){
        for(float[] b:boxes)if(b[0]<x+w&&b[0]+b[2]>x&&b[1]<y+h&&b[1]+b[3]>y)return false;
        return true;
    }
    private void dock(List<float[]> boxes){
        // Every widget must stay in reach: stand in the middle, or at the nearest free place.
        float bestX=W/2-169,bestY=H/2+4;
        int best=-1;
        for(int i=0;i<9&&best<2;i++){
            int col=i/3,row=i%3;
            float x=W/2-169+(col==0?0:col==1?380:-380),y=row==0?H/2+4:row==1?Math.max(290,H/2-170):Math.min(H-90,H/2+260);
            int score=!free(boxes,x,y,338,76)?0:!free(boxes,x+86,y-274,166,260)?1:2;
            if(score>best){best=score;bestX=x;bestY=y;}
        }
        float x=bestX,y=bestY;
        forge.mark(x+169-82.7f,y-274,260,true);
        boolean hot=over(x,y,250,76);
        forge.plate("dockmods",x,y,250,76,24,true,2,0,true,hot);
        float w=Iron.width("Mods",32,Iron.BOLD)+44,tx=x+(250-w)/2;
        Iron.icon("grid",tx,y+25,30,Iron.CLOT);Iron.icon("grid",tx,y+23,30,Iron.ON);
        Iron.text("Mods",tx+44,y+39,32,Iron.BOLD,Iron.CLOT);Iron.text("Mods",tx+44,y+37,32,Iron.BOLD,Iron.ON);
        hit("dockmods",x,y,250,76,()->open(Page.MODS)).shape(24,true);
        boolean cape=over(x+262,y,76,76);
        forge.plate("dockcape",x+262,y,76,76,24,true,3,0,false,cape);
        Iron.icon("cape",x+281,y+19,38,cape?Iron.LIT:Iron.KEY);
        if(cape||at("dockcape"))forge.tip("Cosmetics",x+300,y+84,8,W-8);
        hit("dockcape",x+262,y,76,76,()->open(Page.COSMETICS)).shape(24,true);
    }
    private void tools(Widget w,float x,float y,float ww,float hh){
        String name=widgetName(w);
        float nw=wide(name),all=nw+104,tx=Math.max(8,Math.min(W-8-all,x)),ty=y+hh+10;
        if(ty+46>H-8)ty=y-56;
        if(ty<8)ty=Math.min(H-54,y+hh-54);
        forge.key("tool",name,tx,ty,nw,46,21,false,false);
        hit("tool",tx,ty,nw,46,()->show(w,true)).quiet();
        icon("toolgear","gear",null,tx+nw+6,ty,46,false,()->show(w,true));
        icon("toolhide","close",null,tx+nw+58,ty,46,false,()->{
            if(HudProfiles.get().enabled(w))attempt(()->HudProfiles.get().toggle(w));
            widget=null;back=null;
        });
        float gx=Math.min(W-18,x+ww-8),gy=Math.min(H-18,y+hh-8);
        Layout l=StudioConfig.layout(w);
        boolean hot=over(gx-6,gy-6,28,28);
        Iron.fill(gx-2,gy-2,20,20,Iron.RIMMED);Iron.fill(gx,gy,16,16,hot?0xffffffff:Iron.LIT);
        int scale=l.scale;
        hit("size",gx-6,gy-6,28,28,null).quiet().drag(new Drag(){
            float fx=Float.NaN,fy;
            boolean changed;
            @Override public void to(float mx,float my){
                if(Float.isNaN(fx)){fx=mx;fy=my;}
                double run=(mx-fx)*(double)ww+(my-fy)*(double)hh,norm=(double)ww*ww+(double)hh*hh;
                int next=Math.max(50,Math.min(250,(int)Math.round(scale*(1+run/norm))));
                if(l.scale==next)return;
                l.scale=next;l.revision++;changed=true;
                measureWidget(w);
                int i=w.ordinal();
                put(l,HudSnap.clamp(l.x,widths[i],width),HudSnap.clamp(l.y,heights[i],height));
            }
            @Override public void end(){if(changed)StudioConfig.save();}
        });
    }

    // ---- cosmetics

    private static final GoreCosmetics.Cape[] CAPES=GoreCosmetics.Cape.values();
    private int wardrobe;
    private float turn=156;
    private void paintCosmetics(){
        float x=wx+28,y=wy+186,h=bottom()-y;
        chips("ward",new String[]{"Wardrobe","Motion"},wardrobe,x,wy+118,40,22,16,i->wardrobe=i);
        boolean show=GoreCloudCosmetics.viewing();
        float tx=wx+ww-28-14-74,lw=Iron.width("Show capes",22,Iron.BOLD);
        boolean over=over(tx-lw-32,wy+108,lw+120,60);
        Iron.right("Show capes",tx-18,wy+138,22,Iron.BOLD,over||show?Iron.LIT:Iron.LABEL);
        forge.toggle("showcapes",tx,wy+120,show,over);
        hit("showcapes",tx-lw-32,wy+110,lw+120,56,GoreCloudCosmetics::toggleViewing);
        if(wardrobe==1){paintMotion(x,y);return;}
        Iron.iron(Iron.SLOT,x,y,360,h,22,false,0,.2f);
        GoreCosmetics.Cape worn=GoreCosmetics.cape();
        int cape=0;
        for(int i=0;i<CAPES.length;i++)if(CAPES[i]==worn&&show)cape=capes[i];
        if(self!=null&&self.texture!=0){
            Iron.clip(x+4,y+4,352,h-8);
            Doll.draw(self.texture,self.tall,self.slim,cape,turn,x+180,y+h*.46f,Math.min(10.5f,h/52));
            Iron.unclip();
        }
        float was=turn;
        hit("figure",x,y,360,h-90,null).quiet().drag(new Drag(){
            float from=Float.NaN;
            @Override public void to(float mx,float my){if(Float.isNaN(from))from=mx;turn=was+(mx-from)*.6f;}
        });
        String state=GoreCloudCosmetics.wardrobeState(minecraft);
        Iron.lines(state,x+24,y+h-58,312,18,22,Iron.THIN,Iron.SOFT,2);

        int lines=(CAPES.length+3)/4;
        float th=284,all=lines*(th+16)-16,cx=x+384;
        boolean long_=all+8>h;
        float w=long_?784:816,tw=(w-48)/4,top=open(other,cx,y,w,h,all+(long_?8:0))+(long_?4:0);
        for(int i=0;i<CAPES.length;i++){
            GoreCosmetics.Cape item=CAPES[i];
            float ax=cx+i%4*(tw+16),ay=top+i/4*(th+16);
            boolean on=item==worn;
            String key="cape"+item.name();
            if(seen(ay-4,th+8)){
                boolean hot=over(ax,ay,tw,th);
                float dy=hot&&!forge.pressed(ax,ay,tw,th)?-2:0;
                forge.plate(key,ax,ay+dy,tw,th,26,true,4,0,on,hot);
                float px=ax+tw/2-50,py=ay+38+dy;
                if(capes[i]==0)picture(key,"cape",ax+tw/2-46,ay+72+dy,92,on,hot);
                else{
                    Iron.fill(px-3,py-3,106,166,Iron.PIT);
                    Iron.image(capes[i],px,py,100,160,1/64f,1/32f,11/64f,17/32f,true);
                }
                shaded(key,item.label,ax+8,tw-16,ay+232+dy,23,on,hot);
            }
            hit(key,ax,ay,tw,th,()->{
                boolean fresh=item!=GoreCosmetics.cape()&&item!=GoreCosmetics.Cape.OFF;
                GoreCloudCosmetics.equip(minecraft,item);
                if(fresh&&GoreCosmetics.cape()==item)forge.beat();
            }).shape(26,true);
        }
        shut(rail());
    }
    private void paintMotion(float x,float y){
        String[] names={"Original","Subtle","Expressive"};
        float w=ww-56,cw=(w-32)/3;
        for(int part=0;part<2;part++){
            boolean cape=part==0;
            float top=y+14+part*196;
            Iron.text(cape?"Cape":"Hand and crouch",x+4,top+16,26,Iron.BOLD,Iron.INK);
            for(int i=0;i<3;i++){
                float cx=x+i*(cw+16),cy=top+48;
                int preset=i;
                boolean on=MotionPresets.using(cape,i),hot=over(cx,cy,cw,110);
                String key="motion"+part+i;
                forge.plate(key,cx,cy,cw,110,20,true,4,0,on,hot);
                shaded(key,names[i],cx+10,cw-20,cy+55,24,on,hot);
                hit(key,cx,cy,cw,110,()->{if(!(cape?MotionPresets.cape(preset):MotionPresets.hand(preset)))say("Could not save it.");}).shape(20,true);
            }
        }
        Iron.text("Needs Cape motion or Animations turned on. Only you see the change.",x+4,y+430,20,Iron.THIN,Iron.SOFT);
    }

    // ---- party, team, waypoints

    private final StudioTextInput person=new StudioTextInput(16,"Player name");
    {person.enter=this::submitPerson;}
    private boolean addPoint;
    private StudioTextInput[] point;
    private List<Waypoints.Point> points(){return Arrays.asList(Waypoints.current(minecraft));}
    private void submitPerson(){
        String name=person.getText().trim();
        if(name.isEmpty()){say("Type a Minecraft name first.");type(person);return;}
        if(page==Page.PARTY)Party.menuInvite(name);else say(TeamTagger.add(name));
        person.setText("");
    }
    private void paintFolk(){
        float x=wx+28,y=wy+186,right=wx+ww-28;
        chips("folk",new String[]{"Party","Team","Waypoints"},page==Page.PARTY?0:page==Page.TEAM?1:2,x,wy+118,40,22,16,
            i->open(i==0?Page.PARTY:i==1?Page.TEAM:Page.WAYPOINTS));
        if(page==Page.WAYPOINTS){paintPoints(x,y,right);return;}
        boolean party=page==Page.PARTY;
        if(party&&Party.inParty()){right-=wide("Leave");word("leaveparty","Leave",right,wy+115,46,false,Party::menuLeave);right-=10;}
        String act=party?"Invite":"Mark";
        right-=wide(act);word("submit",act,right,wy+115,46,false,this::submitPerson);
        field("person",person,right-10-300,wy+114,300,48,null);
        String line=party?Party.message():"";
        if(!line.isEmpty()){Iron.text(Iron.fit(line,1160,20,Iron.THIN),x+4,y+12,20,Iron.THIN,Iron.SOFT);y+=34;}
        int n=rows.size();
        if(n==0){
            if(party)empty("modPARTY","You are not in a party","Type a name and press Invite. Your party sees your pings and can talk with /gp.");
            else empty("modTEAM_TAGGER","Nobody is marked","Look at a player and press "+StudioInput.Action.MARK.keyName()+", or type the name here.");
            return;
        }
        float top=open(other,x,y,1168,bottom()-y,(n+3)/4*286f-8)+4;
        for(int i=0;i<n;i++){
            Party.Row r=rows.get(i);
            float cx=x+i%4*296,cy=top+i/4*286;
            boolean me=r.title.endsWith(" (you)");
            if(seen(cy,270)){
                tile("person"+r.title,cx,cy,280,270,me);
                Iron.fill(cx+93,cy+27,94,94,Iron.PIT);
                if(i<faces.size())faces.get(i).face(cx+96,cy+30,88);
                shaded("person"+r.title,me?"You":r.title,cx+12,256,cy+150,23,me,false);
                Iron.fill(cx+140-22,cy+194,44,3,r.color|0xff000000);
                Iron.center(Iron.fit(r.detail,256,19,Iron.THIN),cx+12,256,cy+178,19,Iron.THIN,me?Iron.ON_SOFT:Iron.SOFT);
            }
            float ax=cx+140-(r.actions.length*52-6)/2f;
            for(int a=0;a<r.actions.length;a++){
                int one=a;
                icon("do"+r.title+r.actions[a],act(r.actions[a]),r.actions[a],ax+a*52,cy+208,46,false,()->r.run(one));
            }
        }
        shut(rail());
    }
    private static String act(String name){
        switch(name){
            case "Make leader":return "crown";
            case "Join":case "Unblock":return "check";
            case "Block":return "none";
            default:return "close";
        }
    }
    private void tile(String key,float x,float y,float w,float h,boolean on){
        forge.plate(key,x,y,w,h,18,false,4,0,on,false);
    }
    private void openPoint(){
        addPoint=true;
        Entity e=minecraft.camera;
        String[] values={"Waypoint",e==null?"0":""+(int)Math.floor(e.x),e==null?"0":""+(int)Math.floor(e.shape.minY),e==null?"0":""+(int)Math.floor(e.z)};
        point=new StudioTextInput[4];
        for(int i=0;i<4;i++){
            point[i]=new StudioTextInput(i==0?32:11,i==0?"Name":"0");
            point[i].setText(values[i]);point[i].enter=this::savePoint;
        }
        type(point[0]);point[0].selectAll();
    }
    private void savePoint(){
        StudioConfig.error="";
        Waypoints.add(minecraft,point[0].getText(),point[1].getText(),point[2].getText(),point[3].getText());
        if(!StudioConfig.error.isEmpty())return;
        addPoint=false;point=null;type(null);
        say(Mod.WAYPOINTS.enabled?"Waypoint saved.":"Saved. Turn on Waypoints to see it in the world.");
    }
    private void paintPoints(float x,float y,float right){
        if(addPoint){
            if(point==null)openPoint();
            String[] names={"Name","X","Y","Z"};
            for(int i=0;i<4;i++){
                Iron.text(names[i],x+14,y+34+i*62,22,Iron.BOLD,Iron.LABEL);
                field("point"+i,point[i],x+150,y+10+i*62,490,48,null);
            }
            float at=x+150;
            at+=word("savepoint","Save",at,y+268,50,true,this::savePoint)+10;
            word("nopoint","Cancel",at,y+268,50,false,()->{addPoint=false;point=null;type(null);StudioConfig.error="";});
            return;
        }
        word("newpoint","New waypoint",right-wide("New waypoint"),wy+115,46,false,this::openPoint);
        List<Waypoints.Point> list=points();
        int n=list.size();
        if(n==0){empty("modWAYPOINTS","No waypoints here","Press New waypoint to save the place you stand on.");return;}
        float top=open(other,x,y,1168,bottom()-y,(n+3)/4*286f-8)+4;
        for(int i=0;i<n;i++){
            Waypoints.Point p=list.get(i);
            float cx=x+i%4*296,cy=top+i/4*286;
            if(seen(cy,270)){
                tile("place"+i,cx,cy,280,270,false);
                Iron.icon("modWAYPOINTS",cx+96,cy+30,88,StudioColors.argb(p.color)|0xff000000);
                shaded("place"+i,p.name,cx+12,256,cy+150,23,false,false);
                Iron.center(p.x+" / "+p.y+" / "+p.z,cx+12,256,cy+178,19,Iron.THIN,Iron.SOFT);
            }
            icon("drop"+i,"trash","Remove",cx+117,cy+208,46,false,()->Waypoints.remove(p));
        }
        shut(rail());
    }

    // ---- Gore's own settings

    private static final RenderOptions.Feature[] FEATURES=RenderOptions.Feature.values();
    private void paintSettings(){
        float x=wx+28,y=wy+186,right=wx+ww-28;
        chips("own",new String[]{"Controls","Performance","Profiles"},page==Page.CONTROLS?0:page==Page.PERFORMANCE?1:2,x,wy+118,40,22,16,
            i->open(i==0?Page.CONTROLS:i==1?Page.PERFORMANCE:Page.PROFILES));
        if(page==Page.PROFILES){paintProfiles(x,y,right);return;}
        List<Row> list=new ArrayList<>();
        if(page==Page.PERFORMANCE){
            right-=wide("All on");word("allon","All on",right,wy+115,46,false,()->attempt(()->RenderOptions.setAllLive(true,minecraft)));
            right-=wide("All off")+10;word("alloff","All off",right,wy+115,46,false,()->attempt(()->RenderOptions.setAllLive(false,minecraft)));
            performanceRows(list,true);
        }else{
            for(StudioInput.Action action:StudioInput.availableActions()){Row row=bindRow(action);row.plain=row.help.isEmpty();list.add(row);}
            list.add(toggle("left","Dock menu left","",StudioConfig.left,()->{StudioConfig.left=!StudioConfig.left;StudioConfig.save();}));
            lookRows(list);
            list.add(toggle("calm","Reduce motion","",StudioConfig.reducedMotion,()->{StudioConfig.reducedMotion=!StudioConfig.reducedMotion;StudioConfig.save();}));
            list.add(toggle("minimalbob","Minimal bobbing","While view bobbing is on",StudioConfig.minimalBob,()->{StudioConfig.minimalBob=!StudioConfig.minimalBob;StudioConfig.save();}));
            list.add(toggle("discord","Discord activity",DiscordPresence.supported()?"Shows only that you play Gore Client.":"Does not work on this computer.",
                StudioConfig.discordPresence,()->{StudioConfig.setDiscordPresence(!StudioConfig.discordPresence);StudioConfig.save();}));
            list.add(toggle("online","Online capes and badges","Other Gore players see your cape and that you use Gore. You also see theirs.",
                dev.goreclient.port1710.studio.Privacy.online(),()->{if(!dev.goreclient.port1710.studio.Privacy.online(!dev.goreclient.port1710.studio.Privacy.online()))say("Could not save this. It counts until you close the game.");}));
            list.add(toggle("count","Player count","Counts you on goreclient.com/stats, without your name.",
                dev.goreclient.port1710.studio.Privacy.counted(),()->{if(!dev.goreclient.port1710.studio.Privacy.counted(!dev.goreclient.port1710.studio.Privacy.counted()))say("Could not save this. It counts until you close the game.");}));
            list.add(toggle("support","Support info","Lets Gore staff see your version, PC specs and last crash to help you. Off also deletes it.",
                dev.goreclient.port1710.party.SupportInfo.on(),()->{if(!dev.goreclient.port1710.party.SupportInfo.choose(!dev.goreclient.port1710.party.SupportInfo.on()))say("Could not save this. It counts until you close the game.");}));
            if(wh>=740){keyboard(x+(1200-1140)/2f,y+4);y+=334;}
        }
        float tall=height(list,1168)+8;
        if(jump!=null){
            float at=aimed(list,1168);
            jump=null;
            if(at>=0)other.set(Math.max(0,Math.min(tall-(bottom()-y),at-60)));
        }
        float top=open(other,x,y,1168,bottom()-y,tall)+4;
        paint(list,x,top,1168);
        shut(rail());
    }
    /** The search finds these too, except what does nothing here. */
    private void performanceRows(List<Row> list,boolean all){
        list.add(choice("worldscale","Lower resolution","For slow graphics cards. Draws the world smaller and stretches it. The HUD stays sharp.",
            dev.goreclient.port1710.performance.WorldScale.NAMES,dev.goreclient.port1710.performance.WorldScale.picked(),i->attempt(()->dev.goreclient.port1710.performance.WorldScale.pick(i))));
        if(dev.goreclient.port1710.performance.GrassAmount.offered())list.add(choice("tallgrass","Tall grass","Less grass gives more FPS in fields. Flowers and crops stay.",dev.goreclient.port1710.performance.GrassAmount.NAMES,dev.goreclient.port1710.performance.GrassAmount.picked(),i->attempt(()->dev.goreclient.port1710.performance.GrassAmount.pick(i))));
        for(RenderOptions.Feature f:FEATURES){
            if(f.available())list.add(toggle("perf"+f.name(),f.label,"",f.enabled(),()->attempt(()->RenderOptions.toggle(f,minecraft))));
            else if(all){Row row=off("perf"+f.name(),f.label,"","Not here");row.plain=true;list.add(row);}
        }
    }
    /** How the menus look. The search finds these too. */
    private void lookRows(List<Row> list){
        list.add(choice("menutheme","Menu theme","",Look.NAMES,StudioConfig.menuTheme,i->{pickNothing();StudioConfig.menuTheme=i;StudioConfig.save();}));
        int look=StudioConfig.menuTheme;
        if(look!=Look.GORE)color(list,"menucolor","Menu color","",StudioConfig.menuColor(look),Look.colors(look),v->{
            if(look==Look.SUN)StudioConfig.sunColor=v;else StudioConfig.hannahColor=v;
        });
        else list.add(toggle("gorefont","Gore Client font","The scratched letters from the first main menu, in every Gore menu.",
            StudioConfig.goreFont,()->{StudioConfig.goreFont=!StudioConfig.goreFont;StudioConfig.save();}));
    }
    private Row bindRow(StudioInput.Action action){
        String help=page!=Page.MODS?"":action==StudioInput.Action.TOGGLE_CHAT?"Hides the chat while it is closed":
            action==StudioInput.Action.TOGGLE_SCOREBOARD?"Hides or shows the sidebar":"";
        String also=StudioInput.shares(minecraft,action.key);
        if(also!=null)help="Also on this key: "+also;
        Row row=keys("bind"+action.name(),action.title,help,170,new Key(capture==action?"Press a key":action.keyName(),capture==action,()->{
            capture=action;say("Press a key or mouse button. Backspace clears, Esc cancels.");
        }));
        return row;
    }
    private void bind(int key){
        StudioInput.Action action=capture;
        if(StudioInput.refuses(minecraft,key)){say("This button is for hitting and placing. Pick another one.");return;}
        String lost=StudioInput.assign(action,key),also=StudioInput.shares(minecraft,key);capture=null;
        say(!StudioConfig.save()?"Could not save it.":lost!=null?lost+" was on this key. It has no key now.":also!=null?"Saved. "+also+" is on this key too, so both happen.":"");
    }
    // ---- a drawn keyboard, with the keys Gore uses filled in

    private static final Object[][] KEYS={
        {"Esc",1f,Keyboard.KEY_ESCAPE,"1",1f,Keyboard.KEY_1,"2",1f,Keyboard.KEY_2,"3",1f,Keyboard.KEY_3,"4",1f,Keyboard.KEY_4,"5",1f,Keyboard.KEY_5,"6",1f,Keyboard.KEY_6,
            "7",1f,Keyboard.KEY_7,"8",1f,Keyboard.KEY_8,"9",1f,Keyboard.KEY_9,"0",1f,Keyboard.KEY_0,"-",1f,Keyboard.KEY_MINUS,"=",1f,Keyboard.KEY_EQUALS,"Back",2f,Keyboard.KEY_BACK},
        {"Tab",1.5f,Keyboard.KEY_TAB,"Q",1f,Keyboard.KEY_Q,"W",1f,Keyboard.KEY_W,"E",1f,Keyboard.KEY_E,"R",1f,Keyboard.KEY_R,"T",1f,Keyboard.KEY_T,"Y",1f,Keyboard.KEY_Y,
            "U",1f,Keyboard.KEY_U,"I",1f,Keyboard.KEY_I,"O",1f,Keyboard.KEY_O,"P",1f,Keyboard.KEY_P,"[",1f,Keyboard.KEY_LBRACKET,"]",1f,Keyboard.KEY_RBRACKET,"\\",1.5f,Keyboard.KEY_BACKSLASH},
        {"Caps",1.75f,Keyboard.KEY_CAPITAL,"A",1f,Keyboard.KEY_A,"S",1f,Keyboard.KEY_S,"D",1f,Keyboard.KEY_D,"F",1f,Keyboard.KEY_F,"G",1f,Keyboard.KEY_G,"H",1f,Keyboard.KEY_H,
            "J",1f,Keyboard.KEY_J,"K",1f,Keyboard.KEY_K,"L",1f,Keyboard.KEY_L,";",1f,Keyboard.KEY_SEMICOLON,"'",1f,Keyboard.KEY_APOSTROPHE,"Enter",2.25f,Keyboard.KEY_RETURN},
        {"Shift",2.25f,Keyboard.KEY_LSHIFT,"Z",1f,Keyboard.KEY_Z,"X",1f,Keyboard.KEY_X,"C",1f,Keyboard.KEY_C,"V",1f,Keyboard.KEY_V,"B",1f,Keyboard.KEY_B,"N",1f,Keyboard.KEY_N,
            "M",1f,Keyboard.KEY_M,",",1f,Keyboard.KEY_COMMA,".",1f,Keyboard.KEY_PERIOD,"/",1f,Keyboard.KEY_SLASH,"Right Shift",2.75f,Keyboard.KEY_RSHIFT},
        {"Ctrl",1.5f,Keyboard.KEY_LCONTROL,"Win",1.25f,Keyboard.KEY_LMETA,"Alt",1.5f,Keyboard.KEY_LMENU,"Space",6.25f,Keyboard.KEY_SPACE,"Alt",1.5f,Keyboard.KEY_RMENU,
            "Menu",1.25f,Keyboard.KEY_APPS,"Ctrl",1.75f,Keyboard.KEY_RCONTROL}};
    private void keyboard(float x,float y){
        for(int r=0;r<KEYS.length;r++){
            float at=x;
            for(int i=0;i<KEYS[r].length;i+=3){
                float w=(Float)KEYS[r][i+1]*60.5f;
                cap((String)KEYS[r][i],(Integer)KEYS[r][i+2],at,y+r*62,w-5,57);
                at+=w;
            }
        }
        cap("L",-100,x+954,y,70,94);cap("M",-98,x+1024,y,46,94);cap("R",-99,x+1070,y,70,94);
        Iron.iron(Iron.SLOT,x+954,y+98,186,207,18,true,0,.6f);
        Iron.center("Mouse",x+954,186,y+202,18,Iron.THIN,Iron.CAP);
    }
    private void cap(String name,int code,float x,float y,float w,float h){
        StudioInput.Action user=null;String names="";
        for(StudioInput.Action a:StudioInput.availableActions())if(a.key!=0&&a.key==code){user=a;names+=(names.isEmpty()?"":", ")+a.title;}
        String key="cap"+code;
        boolean on=user!=null,hot=on&&over(x,y,w,h);
        forge.cap(key,x,y,w,h,on||capture!=null&&hot,hot);
        Iron.center(name,x,w,y+h/2,18,on?Iron.BOLD:Iron.THIN,on?forge.words(key,true,false,Iron.CAP):Iron.CAP);
        if(!on)return;
        if(hot)forge.tip(names,x+w/2,y+h+6,wx+8,wx+ww-8);
        StudioInput.Action mine=user;
        hit(key,x,y,w,h,()->{capture=mine;say("Press a key or mouse button. Backspace clears, Esc cancels.");}).quiet();
    }

    private Profile editing,deleting;
    private HudPreset pending;
    private final StudioTextInput profileName=new StudioTextInput(20,"Name");
    {profileName.enter=this::saveProfile;}
    private void editProfile(Profile slot,HudPreset preset){
        deleting=null;pending=preset;editing=slot;StudioConfig.error="";
        profileName.setText(HudProfiles.get().exists(slot)?HudProfiles.get().name(slot):"");
        type(profileName);
    }
    private void saveProfile(){
        if(editing==null)return;
        try{
            HudProfiles profiles=HudProfiles.get();
            String name=profiles.checkedName(editing,profileName.getText());
            if(pending!=null){
                if(!StudioConfig.prepareLayout(editing,pending))return;
                profiles.create(editing,name,pending.enabled());
            }else profiles.saveName(editing,name);
            pending=null;editing=null;widget=null;type(null);StudioConfig.error="";
        }catch(IOException wrong){
            if(wrong instanceof java.nio.file.FileSystemException)StudioConfig.error="Could not save the profile.";
            else if(!HudProfiles.get().protectionNotice().isEmpty())StudioConfig.error=wrong.getMessage();
            else say("Pick a name you have not used yet.");
        }
    }
    private void copyLayout(){
        try{
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(HudPreset.current().encode()),null);
            say("Copied. Send it to a friend, they press Paste.");
        }catch(Exception wrong){say("Could not copy this layout.");}
    }
    private void pasteLayout(){
        Profile next=HudProfiles.get().available();
        if(next==null){say("All profiles are in use. Delete one first.");return;}
        try{
            String text=(String)java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().getData(java.awt.datatransfer.DataFlavor.stringFlavor);
            editProfile(next,HudPreset.decode(text));
        }catch(Exception wrong){say("Copy a Gore layout first, then paste it here.");}
    }
    private void paintProfiles(float x,float y,float right){
        right-=wide("Paste");word("paste","Paste",right,wy+115,46,false,this::pasteLayout);
        right-=wide("Copy layout")+10;word("copy","Copy layout",right,wy+115,46,false,this::copyLayout);
        HudProfiles profiles=HudProfiles.get();
        Profile next=profiles.available();
        List<Profile> list=new ArrayList<>();
        for(Profile p:Profile.values())if(profiles.exists(p)||p==next)list.add(p);
        float tw=(1168-32)/3f,th=320;
        float top=open(other,x,y,1168,bottom()-y,(list.size()+2)/3*(th+16)-8)+4;
        for(int i=0;i<list.size();i++){
            Profile p=list.get(i);
            float cx=x+i%3*(tw+16),cy=top+i/3*(th+16);
            boolean on=profiles.exists(p)&&profiles.current()==p,see=seen(cy,th);
            if(p==next&&editing!=p){
                if(see){
                    boolean hot=over(cx,cy,tw,th);
                    forge.plate("newprofile",cx,cy,tw,th,18,false,4,0,false,hot);
                    picture("newprofile","plus",cx+tw/2-42,cy+84,84,false,hot);
                    shaded("newprofile","New profile",cx+12,tw-24,cy+206,23,false,hot);
                }
                hit("newprofile",cx,cy,tw,th,()->editProfile(p,HudPreset.blank())).shape(18,false);
                continue;
            }
            if(see){tile("profile"+p.name(),cx,cy,tw,th,on);mini(p,cx+tw/2-145,cy+22);}
            float row=cy+th-66;
            if(editing==p){
                field("profilename",profileName,cx+20,cy+th-120,tw-40,46,null);
                float a=wide("Save"),b=wide("Cancel"),at=cx+(tw-a-b-8)/2;
                button("saveprofile","Save",at,row,a,46,21,true,this::saveProfile);
                button("noprofile","Cancel",at+a+8,row,b,46,21,false,()->{editing=null;pending=null;type(null);StudioConfig.error="";});
                continue;
            }
            if(see)shaded("profile"+p.name(),p==deleting?"Delete "+profiles.name(p)+"?":profiles.name(p),cx+12,tw-24,cy+212,23,on,false);
            if(p==deleting){
                float a=wide("Delete"),b=wide("Keep"),at=cx+(tw-a-b-8)/2;
                button("dodelete","Delete",at,row,a,46,21,true,()->{
                    attempt(()->{profiles.delete(p);StudioConfig.prepareLayout(p,HudPreset.blank());});
                    deleting=null;widget=null;
                });
                button("keepit","Keep",at+a+8,row,b,46,21,false,()->deleting=null);
                continue;
            }
            int icons=p==Profile.STANDARD?2:3;
            float use=on?Iron.width("In use",21,Iron.BOLD)+16:wide("Use"),at=cx+(tw-use-icons*52)/2;
            if(on){if(see)Iron.center("In use",at,use,row+23,21,Iron.BOLD,Iron.ON_SOFT);}
            else button("use"+p.name(),"Use",at,row,use,46,21,false,()->{attempt(()->profiles.select(p));widget=null;});
            at+=use+6;
            icon("rename"+p.name(),"pencil","Rename",at,row,46,false,()->editProfile(p,null));at+=52;
            icon("double"+p.name(),"copy","Duplicate",at,row,46,false,()->{
                if(next==null)say("All profiles are in use. Delete one first.");else editProfile(next,HudPreset.of(p));
            });at+=52;
            if(icons==3)icon("delete"+p.name(),"trash","Delete",at,row,46,false,()->{editing=null;deleting=p;});
        }
        shut(rail());
    }
    /** Where the widgets of a profile stand. */
    private void mini(Profile p,float x,float y){
        Iron.fill(x-3,y-3,296,169,Iron.PIT);Iron.fill(x,y,290,163,Iron.MODEL);
        float sx=290f/Math.max(1,width),sy=163f/Math.max(1,height);
        for(Widget w:HudProfiles.get().widgets(p)){
            Layout l=StudioConfig.layout(p,w);
            int i=w.ordinal();
            float a=(widths[i]>0?widths[i]:Math.max(30,w.label.length()*6)*l.scale/100f),b=(heights[i]>0?heights[i]:10*l.scale/100f);
            float px=Math.max(0,Math.min(l.x,width-a)),py=Math.max(0,Math.min(l.y,height-b));
            Iron.fill(x+px*sx,y+py*sy,Math.min(290,Math.max(4,a*sx)),Math.min(163,Math.max(3,b*sy)),Iron.INK&0xffffff|0xb3000000);
        }
    }

    private interface IOAction{void run()throws IOException;}
    private void attempt(IOAction action){try{action.run();StudioConfig.error="";}catch(IOException ex){StudioConfig.error="Could not save settings";}}
}
