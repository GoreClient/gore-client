package gg.gore.sky;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * Many packs leave the picture under your feet empty: elsewhere the game's own flat floor hides it. Here all six sides show,
 * so an empty one goes on from the lower edges of the four sides, and gets softer towards the middle.
 */
final class SkyFloor {
    private static final int MOST=512, EMPTY=6, LIGHT=16, SOLID=200;
    private SkyFloor() {}

    /** Whether there is something under your feet, drawn or made here. */
    static boolean ready(BufferedImage sky) {
        int w=sky.getWidth()/3, h=sky.getHeight()/2;
        if(light(sky,0,0,w,h)>EMPTY) return true;
        // For every place along x or z: the edge below the north, east, south and west side.
        int[][] tile={{1,1},{2,1},{2,0},{0,1}};
        boolean[] turned={false,false,true,true};
        int n=Math.min(MOST,Math.min(w,h)), rows=Math.max(1,h/100);
        float[][][] sums=new float[4][4][n+1];
        double alpha=0, light=0;
        int[] line=new int[w*rows];
        for(int e=0;e<4;e++) {
            sky.getRGB(tile[e][0]*w,tile[e][1]*h+h-rows,w,rows,line,0,w);
            for(int i=0;i<n;i++) {
                double a=0,r=0,g=0,b=0; int count=0;
                for(int x=i*w/n, to=Math.max(x+1,(i+1)*w/n);x<to;x++) for(int y=0;y<rows;y++) {
                    int c=line[y*w+(turned[e]?w-1-x:x)], o=c>>>24;
                    a+=o; r+=(c>>16&255)*o; g+=(c>>8&255)*o; b+=(c&255)*o; count++;
                }
                float[] v={(float)(a/count),(float)(r/count),(float)(g/count),(float)(b/count)};
                for(int k=0;k<4;k++) sums[e][k][i+1]=sums[e][k][i]+v[k];
                alpha+=v[0]; light+=Math.max(v[1],Math.max(v[2],v[3]))/255;
            }
        }
        boolean painted=solid(sky,w,h)>=SOLID;
        // Black below a dark night is meant that way.
        if(painted && light/(4*n)<LIGHT) return true;
        // A sky that ends above the horizon has nothing to go on from.
        if(alpha/(4*n)<SOLID) return painted;
        int[] out=new int[n*n];
        for(int y=0;y<n;y++) for(int x=0;x<n;x++) {
            int[] away={y,n-1-x,n-1-y,x};
            double total=0,a=0,r=0,g=0,b=0;
            for(int e=0;e<4;e++) {
                int at=e==0||e==2?x:y, far=away[e], from=Math.max(0,at-far), to=Math.min(n,at+far+1);
                double weight=1/((far+.5)*(far+.5)), each=weight/(to-from);
                a+=(sums[e][0][to]-sums[e][0][from])*each; r+=(sums[e][1][to]-sums[e][1][from])*each;
                g+=(sums[e][2][to]-sums[e][2][from])*each; b+=(sums[e][3][to]-sums[e][3][from])*each; total+=weight;
            }
            out[y*n+x]=whole(a/total)<<24|whole(r/a)<<16|whole(g/a)<<8|whole(b/a);
        }
        BufferedImage floor=new BufferedImage(n,n,BufferedImage.TYPE_INT_ARGB);
        floor.setRGB(0,0,n,n,out,0,n);
        int[] row=new int[w];
        BufferedImage large=scaled(floor,w,h);
        for(int y=0;y<h;y++) { large.getRGB(0,y,w,1,row,0,w); sky.setRGB(0,y,w,1,row,0,w); }
        return true;
    }

    /** How bright a part is on average, 0 to 255. See-through counts as dark. */
    private static double light(BufferedImage sky,int left,int top,int w,int h) {
        int step=Math.max(1,h/128), seen=0;
        double sum=0;
        int[] row=new int[w];
        for(int y=step/2;y<h;y+=step) {
            sky.getRGB(left,top+y,w,1,row,0,w);
            for(int x=step/2;x<w;x+=step) {
                int c=row[x];
                sum+=Math.max(c>>16&255,Math.max(c>>8&255,c&255))*(c>>>24)/255.0; seen++;
            }
        }
        return seen==0?255:sum/seen;
    }
    /** How much of the floor is not see-through, 0 to 255. */
    private static double solid(BufferedImage sky,int w,int h) {
        long sum=0; int seen=0, step=Math.max(1,Math.min(w,h)/64);
        for(int y=step/2;y<h;y+=step) for(int x=step/2;x<w;x+=step) {sum+=sky.getRGB(x,y)>>>24; seen++;}
        return seen==0?255:sum/(double)seen;
    }
    private static int whole(double v) {return v>=254.5?255:v>0?(int)(v+.5):0;}

    static BufferedImage scaled(BufferedImage from,int w,int h) {
        BufferedImage to=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=to.createGraphics();
        g.setComposite(java.awt.AlphaComposite.Src);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(from,0,0,w,h,null);
        g.dispose();
        return to;
    }
}
