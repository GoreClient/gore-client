package dev.goreclient.port1710.hud;

/** Right-aligned, fixed-size graph. Narrow charts keep spikes over the full requested time range. */
final class MetricHistory {
    private final int[] ring=new int[180],bars=new int[180];
    private int count,head,mode=-1,lastSpan=-1,lastColumns=-1;
    private long last;
    int first,columns,peak;
    private int actualPeak;
    void add(int value,int kind,long now){
        if(mode!=kind||now-last>5_000_000_000L)count=0;
        mode=kind;
        last=now;
        ring[head]=Math.max(0,value);
        head=(head+1)%ring.length;
        count=Math.min(count+1,ring.length);
        lastSpan=-1;
    }
    void project(int width,int span){
        columns=Math.min(width,span);
        if(lastSpan==span&&lastColumns==columns)return;
        geometryWidth=-1;
        lastSpan=span;
        lastColumns=columns;
        int n=Math.min(span,count);
        first=(span-n)*columns/span;
        java.util.Arrays.fill(bars,first,columns,0);
        actualPeak=0;
        int start=head+ring.length-n;
        for(int i=0;i<n;i++){
            int column=(span-n+i)*columns/span;
            int value=ring[(start+i)%ring.length];
            bars[column]=Math.max(bars[column],value);
            actualPeak=Math.max(actualPeak,value);
        }
        peak=Math.max(1,actualPeak);
    }
    int value(int column){return bars[column];}
    int current(){return count==0?0:ring[(head+ring.length-1)%ring.length];}
    int actualPeak(){return actualPeak;}
    private int shownCurrent,shownPeak;
    private String shownReadout;
    // Call after project: a span change can change the peak without a new sample.
    String readout(){
        int value=current();
        if(shownReadout==null || value!=shownCurrent || actualPeak!=shownPeak){
            shownReadout=value+" / "+actualPeak+" peak";
            shownCurrent=value;
            shownPeak=actualPeak;
        }
        return shownReadout;
    }
    // Merge only touching bars with identical rounded height; no per-frame allocation.
    private int geometryWidth=-1, geometryHeight=-1;
    private final int[] rightEdges=new int[180], pixelHeights=new int[180];
    int runCount,runStart;
    int right(int i){return rightEdges[i];}
    int height(int i){return pixelHeights[i];}
    void prepareBars(int width,int height,int span) {
        project(width,span);
        if (geometryWidth==width && geometryHeight==height) return;
        runCount=0;
        runStart=width*first/columns;
        for (int i=first;i<columns;i++) {
            int pixels=Math.max(1,Math.round((height-1)*(value(i)/(float)peak)));
            if (runCount==0 || pixelHeights[runCount-1]!=pixels) pixelHeights[runCount++]=pixels;
            rightEdges[runCount-1]=width*(i+1)/columns;
        }
        geometryWidth=width;
        geometryHeight=height;
    }
}
