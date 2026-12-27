package gg.gore.menu;

/** The one shader of the calm looks, GLSL 1.20: a flat part with two cut corners, a thin line around it, or its soft shadow. */
final class CalmShader {
    private CalmShader(){}
    static final String BOX="#version 120\n"+
        "uniform vec4 U0,U1,U2,U3,U4,U5;\n"+
        "#define size U0.xy\n#define cut U0.z\n#define px U0.w\n#define head U3.x\n#define al U3.y\n#define grow U3.z\n"+
        "float box(vec2 p){vec2 q=min(p,size-p);return min(min(q.x,q.y),(min(p.x+p.y,size.x+size.y-p.x-p.y)-cut)*.7071);}\n"+
        "void main(){vec2 p=gl_TexCoord[0].xy-grow;float e=box(p);\n"+
        "if(grow>0.){float s=smoothstep(-grow,grow*.7,e);gl_FragColor=vec4(0.,0.,0.,s*s*U1.a*al);return;}\n"+
        "if(e<-1.)discard;\n"+
        // the world shows through a preview
        "if(U4.z>0.){vec2 k=min(p-U4.xy,U4.zw-p);if(min(min(k.x,k.y),(min(k.x+k.y,U4.z-U4.x+U4.w-U4.y-k.x-k.y)-16.)*.7071)>0.)discard;}\n"+
        "vec4 c=U1;float up=1.-smoothstep(head-.5*px,head+.5*px,p.y);c.rgb=mix(c.rgb,U5.rgb,up);"+
        "c.rgb=mix(c.rgb,U2.rgb,U5.a*(1.-smoothstep(.4,.4+px,abs(p.y-head))));\n"+
        "if(U2.a>0.){float t=1.-smoothstep(U2.a-.5*px,U2.a+.5*px,e);c.rgb=mix(c.rgb*c.a,U2.rgb,t)/max(.001,mix(c.a,1.,t));c.a=mix(c.a,1.,t);}\n"+
        "float a=c.a*smoothstep(-.6*px,.6*px,e)*al;gl_FragColor=vec4(c.rgb*a,a);}";
}
