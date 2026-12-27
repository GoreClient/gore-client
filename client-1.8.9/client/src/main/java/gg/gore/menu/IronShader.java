package gg.gore.menu;

/** The two small shaders of Gore's menus, GLSL 1.20. Port of art/right-shift-2/b-client/src/blood.js. No loops, one texture each. */
final class IronShader {
    private IronShader(){}

    /** Blood on whatever is on. It spreads from a point until it meets the cut edge of its box. 7 reads of the noise. */
    static final String BLOOD="#version 120\n"+
        "uniform sampler2D n;uniform vec4 U0,U1,U2,U3;uniform float al;\n"+
        "#define size U0.xy\n#define org U0.zw\n#define rad U1.x\n#define seed U1.y\n#define cut U1.z\n#define wet U1.w\n"+
        "#define gap U2.x\n#define px U2.y\n#define nick U2.z\n#define bay U2.w\n#define fly U3.x\n#define duo U3.y\n#define hard U3.z\n#define live U3.w\n"+
        "float box(vec2 p){vec2 q=min(p,size-p);float e=min(q.x,q.y);"+
        "e=min(e,((duo>.5?min(p.x+p.y,size.x+size.y-p.x-p.y):q.x+q.y)-cut)*.7071);"+
        "if(nick>0.){vec2 k=vec2(size.x-p.x,p.y);e=min(e,max(max(k.x,k.y)-nick,(k.x+k.y-nick*1.62)*.7071));}return e;}\n"+
        // How deep the blood is here, in pixels from its own edge. At rest it lies tight in the iron, while it spreads the front is uneven.
        "float deep(vec2 p,vec4 a,vec4 b){float d=length(p-org)*(1.+.95*(a.r-.5))-30.*(b.g-.5)*min(1.,rad/60.);float x=rad-d;"+
        "if(fly>0.){vec2 c=floor(p/19.);vec4 z=texture2D(n,fract(c*vec2(.371,.617)+seed*.13));vec2 o=(c+.3+.4*z.rg)*19.;"+
        "float w=length(o-org)*.70;x=max(x,min(1.,(rad-w)/16.)*(.8+7.*z.b*z.b)-length(p-o));}"+
        "float y=box(p)-gap-gap*bay*1.7*smoothstep(.5,.95,a.b),m=max(0.,8.-abs(x-y))/8.;return min(x,y)-m*m*2.;}\n"+
        "vec4 A(vec2 p){return texture2D(n,p/900.+vec2(seed*.37,seed*.71));}\n"+
        "vec4 B(vec2 p){return texture2D(n,p/420.+vec2(seed*.53,seed*.19));}\n"+
        "void main(){vec2 p=gl_TexCoord[0].xy,e=vec2(1.5,0.);vec4 a=A(p),b=B(p);float h=deep(p,a,b);if(h<-1.)discard;\n"+
        "vec4 ax=A(p+e.xy),ay=A(p+e.yx),bx=B(p+e.xy),by=B(p+e.yx);"+
        "vec2 g=vec2(deep(p+e.xy,ax,bx)-h,deep(p+e.yx,ay,by)-h)/e.x;"+
        "float k=clamp(h/8.,0.,1.),sl=1.-k;sl*=sl*1.5;if(hard>.5)sl=.9*(1.-smoothstep(2.,2.6,h));\n"+
        "vec2 rip=vec2(a.g-A(p+vec2(7.,0.)).g,a.g-A(p+vec2(0.,7.)).g)*2.1*(1.-.8*hard);"+
        "vec3 N=normalize(vec3(-g*sl+rip,1.));float lit=dot(N.xy,vec2(-.5,-.86));"+
        "float th=smoothstep(.12,.88,a.g*.7+b.a*.3);\n"+
        "vec3 c=mix(vec3(.515,.020,.032),vec3(.30,.009,.016),mix(th,.35,hard));"+
        "c*=mix(vec3(.78,.68,.68),vec3(1.),live);"+
        "c=mix(vec3(.17,.003,.008),c,smoothstep(0.,mix(3.4,1.2,hard),h));"+
        "c*=1.+.75*lit;c+=wet*vec3(.40,.02,.03);\n"+
        "float u=dot(p,vec2(.0062,.0036))+rip.x*2.2+rip.y*1.2+seed*.07;"+
        "float pane=smoothstep(.0,.07,u-.30)*smoothstep(.62,.36,u)+.55*smoothstep(.0,.03,u-.70)*smoothstep(.80,.76,u);"+
        "float sp=smoothstep(.38,.66,lit)*smoothstep(1.,2.6,h);"+
        "c+=vec3(1.,.55,.50)*(pane*.085*k*(1.-hard)*mix(.45,1.,live)+sp*(.55+.35*wet)*(1.-.62*hard));"+
        "float t=smoothstep(-.6*px,.8*px,h)*al;gl_FragColor=vec4(c*t,t);}";

    /** The iron: window, plates, keys, slots, bone blocks and the focus ring. */
    static final String IRON="#version 120\n"+
        "uniform sampler2D n;uniform vec4 U0,U1,U2,U3;\n"+
        "#define size U0.xy\n#define shift U0.zw\n#define cut U1.x\n#define px U1.y\n#define kind U1.z\n#define hot U1.w\n#define head U2.x\n#define al U2.y\n#define duo U2.z\n"+
        "float box(vec2 p){vec2 q=min(p,size-p);float e=min(q.x,q.y);"+
        "return min(e,((duo>.5?min(p.x+p.y,size.x+size.y-p.x-p.y):q.x+q.y)-cut)*.7071);}\n"+
        "void main(){vec2 p=gl_TexCoord[0].xy;float e=box(p);if(e<-1.)discard;"+
        // the world shows through a preview
        "if(U3.z>0.){vec2 k=min(p-U3.xy,U3.zw-p);if(min(min(k.x,k.y),(k.x+k.y-18.)*.7071)>0.)discard;}"+
        "vec4 t=texture2D(n,(p+shift)/512.);float g=t.r-.5,m=t.g-.5,s=t.b;float y=p.y/size.y;"+
        "vec2 d=vec2(box(p+vec2(1.,0.))-e,box(p+vec2(0.,1.))-e);float up=dot(d,vec2(.35,.94));vec3 c;float a=1.;\n"+
        // window: solid iron head, smoked glass below, heavy rim
        "if(kind<.5){float hd=1.-smoothstep(head-.5,head+.5,p.y);vec3 iron=vec3(.066,.051,.053)*(1.+g*.55+m*.9)+s*.05;"+
        "vec3 glass=vec3(.030,.020,.023)*(1.+m*.6);c=mix(glass,iron,hd);a=mix(.875,1.,hd);"+
        "c=mix(c,vec3(.005),(1.-smoothstep(head,head+7.,p.y))*step(head,p.y)*.8);"+
        "float rim=1.-smoothstep(4.6,5.4,e);vec3 r=vec3(.115,.088,.090)*(1.+g*.6);"+
        "r+=max(up,0.)*vec3(.20,.165,.160)*smoothstep(1.6,2.4,e)*(1.-smoothstep(3.6,4.4,e));r*=1.-.55*max(-up,0.);"+
        "c=mix(c,r,rim);a=mix(a,1.,rim);c=mix(vec3(.004),c,smoothstep(1.2,2.,e));}\n"+
        // plate or key: raised
        "else if(kind<1.5){c=mix(vec3(.176,.143,.146),vec3(.105,.083,.086),y)*(1.+g*.42+m*.62)+s*.055;c*=1.+hot*.55;"+
        "c+=max(up,0.)*vec3(.165,.135,.130)*(1.+hot*.8)*(1.-smoothstep(2.2,3.,e));c*=1.-.62*max(-up,0.)*(1.-smoothstep(3.4,4.2,e));"+
        "c=mix(vec3(.004),c,smoothstep(.7,1.4,e));}\n"+
        // slot: cut in
        "else if(kind<2.5){c=vec3(.018,.011,.013)*(1.+g*.5);a=.86;c+=hot*vec3(.03,.024,.024);"+
        "float top=max(up,0.)*(1.-smoothstep(1.,5.,e));c*=1.-top;a=mix(a,1.,top);"+
        "float low=max(-up,0.)*(1.-smoothstep(1.4,2.2,e));c=mix(c,vec3(.23,.185,.18),low*.9);"+
        "float si=(1.-abs(up))*(1.-smoothstep(1.,1.8,e));c=mix(c,vec3(.10,.08,.08),si*.6);}\n"+
        // bone block: the part you push
        "else if(kind<3.5){c=mix(vec3(.97,.925,.85),vec3(.80,.74,.67),y)*(1.+g*.03);c*=1.+hot*.06;"+
        "c*=1.-.42*max(-up,0.)*(1.-smoothstep(3.,3.8,e));c=mix(vec3(.02),c,smoothstep(.5,1.3,e));}\n"+
        // only there when you point at it
        "else if(kind<4.5){c=vec3(.175,.142,.145)*(1.+g*.4);a=hot;}\n"+
        // scroll bar
        "else if(kind<5.5){c=vec3(.42,.35,.34)*(1.+g*.3)*(1.+hot*.5);c*=1.-.4*max(-up,0.)*(1.-smoothstep(2.,3.,e));}\n"+
        // smoked iron over a picture: its light, bark and grain come through
        "else if(kind>7.5){c=vec3(.040,.028,.022)*(1.+g*.5+m*.7);a=.80-.16*hot;c+=hot*vec3(.030,.020,.013);"+
        "float top=max(up,0.)*(1.-smoothstep(1.8,2.8,e));c=mix(c,vec3(.40,.31,.23)*(.62+.38*hot),top*.75);a=mix(a,.92,top);"+
        "float si=(1.-abs(up))*(1.-smoothstep(1.2,2.,e));c=mix(c,vec3(.17,.125,.095)*(1.+hot*.6),si*.8);"+
        "c=mix(c,vec3(.004),max(-up,0.)*(1.-smoothstep(2.2,3.2,e))*.8);a=mix(.75,a,smoothstep(.6,1.3,e));c*=smoothstep(.5,1.3,e);}\n"+
        // the edge of a slot, for a hole
        "else if(kind>6.5){if(e>7.)discard;c=vec3(.018,.011,.013);float low=max(-up,0.)*(1.-smoothstep(1.4,2.2,e));"+
        "c=mix(c,vec3(.23,.185,.18),low*.9);c=mix(c,vec3(.10,.08,.08),(1.-abs(up))*(1.-smoothstep(1.,1.8,e))*.6);}\n"+
        // keyboard focus
        "else{if(e>4.5)discard;c=mix(vec3(0.),vec3(1.,.96,.88),smoothstep(.4,1.2,e));a=1.-smoothstep(3.7,4.5,e);}\n"+
        "a*=smoothstep(-.6*px,.7*px,e)*al;gl_FragColor=vec4(c*a,a);}";
}
