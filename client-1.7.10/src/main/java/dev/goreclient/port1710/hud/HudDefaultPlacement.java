package dev.goreclient.port1710.hud;

import dev.goreclient.port1710.studio.StudioConfig.Layout;

/**
 * First-fit for widgets that have never been positioned. Both editor and game feed
 * actual display bounds in widget order. Coordinates read from disk or assigned by
 * a drag, resize or nudge are reserved first; this class never changes those.
 * The arrays are bounded by the widget inventory. No allocations in layout.
 */
public final class HudDefaultPlacement {
    // Editor selection extends two pixels in each direction. Leave one pixel between.
    private static final int GAP=5;
    private final Layout[] items;
    private final int[] x,y,w,h;
    private final boolean[] automatic;
    private int size,previous,screenW,screenH;
    private boolean dirty;
    public HudDefaultPlacement(int count){
        items=new Layout[count];automatic=new boolean[count];
        x=new int[count+1];y=new int[count+1];w=new int[count+1];h=new int[count+1];
    }
    public void begin(int width,int height){
        dirty=width!=screenW||height!=screenH;
        screenW=width;screenH=height;previous=size;size=0;
    }
    private static int clamp(int p,int extent,int screen){
        return Math.max(0,Math.min(p,screen-extent));
    }
    public void add(Layout item,int width,int height){
        int i=size++;
        int left=clamp(item.x,width,screenW),top=clamp(item.y,height,screenH);
        if(item!=items[i]||item.automatic!=automatic[i]||x[i]!=left||y[i]!=top||w[i]!=width||h[i]!=height)dirty=true;
        items[i]=item;automatic[i]=item.automatic;x[i]=left;y[i]=top;w[i]=width;h[i]=height;
    }
    public void arrange(){
        if(!dirty&&previous==size)return;
        // Reserve the vanilla hotbar. Its physical pixels scale with the same GUI.
        x[size]=Math.max(0,screenW/2-91);w[size]=Math.min(182,screenW);
        y[size]=Math.max(0,screenH-22);h[size]=Math.min(22,screenH);
        for(int i=0;i<size;i++){
            if(!automatic[i])continue;
            int right=Math.max(0,screenW-w[i]),bottom=Math.max(0,screenH-h[i]);
            int bestX=Integer.MAX_VALUE,bestY=Integer.MAX_VALUE;
            // Candidate columns are the left margin and the right edges of
            // all already placed items. Occupied rows jump to the next free edge.
            for(int c=-1;c<=size;c++){
                if(c>=i && c<size && automatic[c])continue;
                int px=c<0?Math.min(8,right):x[c]+w[c]+GAP;
                if(px>right||px>=bestX)continue;
                int py=Math.min(8,bottom);
                while(py<=bottom){
                    int next=py;
                    for(int j=0;j<=size;j++){
                        if(j>=i && j<size && automatic[j])continue;
                        if(px>=x[j]+w[j]+GAP||x[j]>=px+w[i]+GAP)continue;
                        if(py>=y[j]+h[j]+GAP||y[j]>=py+h[i]+GAP)continue;
                        next=Math.max(next,y[j]+h[j]+GAP);
                    }
                    if(next==py){bestX=px;bestY=py;break;}
                    py=next;
                }
            }
            // Saturated or tiny viewport: keep control reachable. Never shrink,
            // hide or move a player's explicit placement to manufacture space.
            if(bestX==Integer.MAX_VALUE){bestX=Math.min(8,right);bestY=Math.min(8+i*15,bottom);}
            x[i]=bestX;y[i]=bestY;
            Layout item=items[i];
            if(item.x!=bestX||item.y!=bestY){item.x=bestX;item.y=bestY;item.revision++;}
        }
    }
}
