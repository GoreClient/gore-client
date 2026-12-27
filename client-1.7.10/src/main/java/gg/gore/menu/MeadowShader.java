package gg.gore.menu;

/** The main menu picture of the calm looks, GLSL 1.20: a meadow by day. Clouds drift, tulips sway, the sun looks at the mouse. No loops. */
final class MeadowShader {
    private MeadowShader(){}
    /** The drifting clouds are one endless strip, this wide and high in picture units. The tulips start at this height. */
    static final String FILM="#version 120\n"+
        "uniform sampler2D tMeadow,tTulips,tClouds,tCut;\n"+
        "uniform vec4 view;   // centre and size of the crop, in picture units\n"+
        "uniform vec2 pan;uniform vec4 air;   // how far the clouds are, the wind, how strong it is, how bright the picture is\n"+
        "uniform vec3 eyes;   // where they look, how far they are open\n"+
        "const vec2 E1=vec2(.60739,.31901),E2=vec2(.66278,.31722),R=vec2(.00800,.02180);\n"+
        "float disc(vec2 d,vec2 at,vec2 r,float s){return 1.-smoothstep(1.-s,1.+s,length((d-at)/r));}\n"+
        "vec3 eye(vec3 c,vec2 p,vec2 at){vec2 d=(p-at-eyes.xy*vec2(.0042,.0062))/R;if(dot(d,d)>4.)return c;\n"+
        " float open=max(eyes.z,.11);d.y=(d.y-(1.-eyes.z)*.25)/open;float a=disc(d,vec2(0.),vec2(1.),.07);\n"+
        " vec3 ink=mix(vec3(.050,.036,.032),vec3(.17,.14,.13),smoothstep(.2,1.1,d.y)*.6);vec2 q=d-eyes.xy*vec2(.10,.06);\n"+
        " float w=max(disc(q,vec2(-.30,-.40),vec2(.33,.29),.16),disc(q,vec2(.30,.34),vec2(.16,.14),.3))*smoothstep(.45,.9,eyes.z);\n"+
        " return mix(c,mix(ink,vec3(.97),w),a);}\n"+
        "void main(){\n"+
        " vec2 s=gl_TexCoord[0].st,p=view.xy+(vec2(s.x,1.-s.y)-.5)*view.zw,far=p+pan*.4;\n"+
        " vec3 c=texture2D(tMeadow,far).rgb;\n"+
        " vec2 q=vec2((p.x+pan.x*.25)*.75-air.x,(p.y+pan.y*.25)/.4074);\n"+
        " if(q.y<1.){vec3 t=texture2D(tClouds,q).rgb;float a=smoothstep(.03,.97,t.g)*(1.-smoothstep(.03,.97,texture2D(tCut,far).b));\n"+
        "  c=mix(c,mix(vec3(.711,.786,.871),vec3(.905,.915,.932),t.r),a);}\n"+
        " c=eye(eye(c,far,E1),far,E2);\n"+
        " if(p.y>.58){vec2 t=vec2(.5+(p.x-.5)*.975,.992-(1.-p.y)*.975)+pan*1.5;float h=clamp((1.02-t.y)/.38,0.,1.);\n"+
        "  float w=sin(air.y+t.x*8.)+.45*sin(air.y*1.63+t.x*23.+t.y*5.);t.x+=w*air.z*h*(.35+.65*h);\n"+
        "  float a=smoothstep(.04,.96,texture2D(tCut,t).r);if(a>0.)c=mix(c,texture2D(tTulips,vec2(t.x,(t.y-.62)/.38)).rgb,a);}\n"+
        " gl_FragColor=vec4(c*air.w,1.);}\n";
}
