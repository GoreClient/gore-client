package gg.gore.menu;

import java.util.Arrays;

/**
 * A player made of twelve boxes, turned by hand. It needs no world and no depth buffer: the boxes are drawn from back to front.
 * Sizes are skin pixels; the feet stand at y 24, the middle of the body is x 0, z 0.
 */
public final class Doll {
    private Doll(){}
    /** One box: middle x, top y, middle z, width, height, depth, its place on the skin, how much it is blown up, its swing. */
    private static final float[][] BODY={
        {0,-8,0,8,8,8, 0,0, 0,0},{0,-8,0,8,8,8, 32,0, .5f,0},
        {0,0,0,8,12,4, 16,16, 0,0},{0,0,0,8,12,4, 16,32, .28f,0},
        {-6,0,0,4,12,4, 40,16, 0,8},{-6,0,0,4,12,4, 40,32, .28f,8},
        {6,0,0,4,12,4, 32,48, 0,-8},{6,0,0,4,12,4, 48,48, .28f,-8},
        {-2,12,0,4,12,4, 0,16, 0,-6},{-2,12,0,4,12,4, 0,32, .27f,-6},
        {2,12,0,4,12,4, 16,48, 0,6},{2,12,0,4,12,4, 0,48, .27f,6}};
    private static final float TILT=(float)Math.toRadians(8);

    private static float sin,cos,ts,tc,originX,originY,zoom;
    private static final float[] px=new float[8],py=new float[8],pz=new float[8];

    /**
     * skin: the texture. tall: a skin of 64 x 64 instead of 64 x 32. cape: 0 for none.
     * turn: 0 shows the face, 180 the back. x, y: the middle of the figure. size: real design pixels for one skin pixel.
     */
    public static void draw(int skin,boolean tall,boolean slim,int cape,float turn,float x,float y,float size){
        sin=(float)Math.sin(Math.toRadians(turn));cos=(float)Math.cos(Math.toRadians(turn));
        ts=(float)Math.sin(TILT);tc=(float)Math.cos(TILT);
        originX=x;originY=y-8*size;zoom=size;
        int count=BODY.length+(cape==0?0:1);
        Integer[] order=new Integer[count];
        final float[] depth=new float[count];
        for(int i=0;i<count;i++){
            order[i]=i;
            if(i==BODY.length)depth[i]=far(0,8,-2.9f);
            else depth[i]=far(BODY[i][0],BODY[i][1]+BODY[i][4]/2,BODY[i][2])+BODY[i][8]*.01f;
        }
        Arrays.sort(order,(a,b)->Float.compare(depth[a],depth[b]));
        for(int i:order){
            if(i==BODY.length){cape(cape);continue;}
            float[] b=BODY[i];
            float u=b[6],v=b[7],sheet=tall?64:32;
            boolean mirror=false;
            if(!tall){
                if(i!=1&&b[8]>0)continue;
                if(i==6){u=40;v=16;mirror=true;}
                if(i==10){u=0;v=16;mirror=true;}
            }
            boolean arm=i>=4&&i<8;
            float w=arm&&slim?3:b[3];
            corners(b[0]+(arm&&slim?b[0]<0?.5f:-.5f:0),b[1],b[2],w,b[4],b[5],b[8],b[9]);
            box(skin,u,v,w,b[4],b[5],64,sheet,mirror);
        }
        Iron.close3();
    }
    private static float far(float x,float y,float z){
        float rz=-x*sin+z*cos;
        return rz*tc+(y-8)*ts*.01f;
    }
    /** The eight corners after the swing of the limb and the turn of the body. z runs toward the face. */
    private static void corners(float x,float y,float z,float w,float h,float d,float grow,float swing){
        float s=(float)Math.sin(Math.toRadians(swing)),c=(float)Math.cos(Math.toRadians(swing));
        for(int i=0;i<8;i++){
            float a=x+((i&1)==0?-w/2-grow:w/2+grow),b=(i&2)==0?-grow:h+grow,e=(i&4)==0?-d/2-grow:d/2+grow;
            place(i,a,y+b*c-e*s,z+b*s+e*c);
        }
    }
    private static void place(int i,float a,float b,float e){
        float rx=a*cos+e*sin,rz=-a*sin+e*cos;
        px[i]=originX+rx*zoom;
        py[i]=originY+((b-0)*tc+rz*ts)*zoom;
        pz[i]=rz*tc-b*ts;
    }
    private static void box(int texture,float u,float v,float w,float h,float d,float sw,float sh,boolean mirror){
        // From the front the player's right side is on the left. Corner bits: 1 right, 2 down, 4 front.
        face(texture,4,5,7,6,u+d,v+d,w,h,sw,sh,mirror,1f);
        face(texture,1,0,2,3,u+d+w+d,v+d,w,h,sw,sh,mirror,.94f);
        face(texture,0,4,6,2,mirror?u+d+w:u,v+d,d,h,sw,sh,mirror,.70f);
        face(texture,5,1,3,7,mirror?u:u+d+w,v+d,d,h,sw,sh,mirror,.78f);
        face(texture,0,1,5,4,u+d,v,w,d,sw,sh,mirror,1.12f);
        face(texture,6,7,3,2,u+d+w,v,w,d,sw,sh,mirror,.55f);
    }
    private static void face(int texture,int a,int b,int c,int d,float u,float v,float w,float h,float sw,float sh,boolean mirror,float light){
        // Only what looks at us.
        if((px[b]-px[a])*(py[c]-py[a])-(py[b]-py[a])*(px[c]-px[a])<=0)return;
        float l=u/sw,r=(u+w)/sw,t=v/sh,e=(v+h)/sh;
        if(mirror){float k=l;l=r;r=k;}
        Iron.quad3(texture,Math.min(1,light),px[a],py[a],l,t,px[b],py[b],r,t,px[c],py[c],r,e,px[d],py[d],l,e);
    }
    private static void cape(int texture){
        float swing=9,s=(float)Math.sin(Math.toRadians(-swing)),c=(float)Math.cos(Math.toRadians(-swing));
        for(int i=0;i<8;i++){
            float a=(i&1)==0?-5:5,b=(i&2)==0?0:16,e=(i&4)==0?-1:0;
            place(i,a,b*c-e*s,-2.3f+b*s+e*c);
        }
        // Its picture is on the side that looks away from the body.
        face(texture,1,0,2,3,1,1,10,16,64,32,false,1f);
        face(texture,4,5,7,6,12,1,10,16,64,32,false,.8f);
        face(texture,0,4,6,2,11,1,1,16,64,32,false,.7f);
        face(texture,5,1,3,7,0,1,1,16,64,32,false,.7f);
        face(texture,0,1,5,4,1,0,10,1,64,32,false,1f);
    }
}
