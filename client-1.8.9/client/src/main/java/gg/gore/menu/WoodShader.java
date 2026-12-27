package gg.gore.menu;

/** The film pass of the main menu, GLSL 1.20. Same numbers as art/main-menu/bleood/src/menu.src.html. No loops. */
final class WoodShader {
    private WoodShader(){}
    static final String FILM="#version 120\n"+
        "uniform sampler2D tHand,tF1,tF2,tNear,tFlame,tMask,tGrain;\n"+
        "uniform vec4 view;   // centre and size of the crop, in picture units\n"+
        "uniform vec2 pan,smear,grainO;uniform vec3 beam;   // beam: x,y,strength\n"+
        "uniform vec4 fire;   // light 1, light 2, near cut (0/1), exposure\n"+
        "uniform vec4 rise;   // how far each fire has climbed, how strong its flames are\n"+
        "uniform vec4 box1,box2,cell;   // where the flames sit; cell of the flame sheet\n"+
        "uniform vec2 glow;uniform float name;uniform float grainA;\n"+
        "vec3 sq(vec3 c){return c*c;}\n"+
        "float cone(vec2 d){float r=length(d*vec2(1.,1.06));float n=texture2D(tGrain,d*.07+.3).r-.5;r*=1.+n*.14;\n"+
        " return 1.65*exp(-r*r*44.)+.36*(1.-smoothstep(.17,.44,r))+.014*exp(-r*r*4.)+.05*(1.-smoothstep(0.,.022,abs(r-.345)));}\n"+
        "float flame(vec2 p,vec4 b,vec2 rs,int k){vec2 q=(p-b.xy)/(b.zw-b.xy);if(q.x<=0.||q.x>=1.||q.y<=0.||q.y>=1.)return 0.;\n"+
        " float w=texture2D(tGrain,vec2(q.x*.8,q.y*.6+grainO.x)).r-.5;float up=smoothstep(1.08-1.4*rs.x,1.42-1.4*rs.x,q.y+w*.25);\n"+
        " vec3 t=texture2D(tFlame,cell.xy+clamp(q,.004,.996)*cell.zw).rgb;float v=k==0?t.r:t.g;return v*v*up*rs.y;}\n"+
        "void main(){\n"+
        " vec2 s=gl_TexCoord[0].st;\n"+
        " vec2 p=view.xy+(vec2(s.x,1.-s.y)-.5)*view.zw;\n"+
        " float z=texture2D(tMask,p).r;                     // 1/distance, for the small hand-held parallax\n"+
        " p+=pan*(.35+1.5*z);\n"+
        " vec2 asp=vec2(1.7778,1.);\n"+
        " vec3 hand=vec3(0.),c=vec3(0.);float nearCut=step(.5,fire.z);\n"+
        " if(nearCut<.5&&beam.z+name>.002){\n"+
        "  vec3 h=sq(texture2D(tHand,p).rgb);\n"+
        "  if(dot(smear,smear)>1e-7){h=(h+sq(texture2D(tHand,p+smear*.25).rgb)+sq(texture2D(tHand,p-smear*.25).rgb)+sq(texture2D(tHand,p+smear*.5).rgb)+sq(texture2D(tHand,p-smear*.5).rgb))*.2;}\n"+
        "  vec2 d=(p-beam.xy-vec2(.332,.55)*(z*.6667-.166))*asp;float I=cone(d)*beam.z;\n"+
        "  vec2 nd=(p-vec2(.143,.372))*asp*vec2(1.,1.5);float nq=dot(nd,nd),N=exp(-nq*52.)*name,Nc=exp(-nq*nq*900.)*name;\n"+
        "  float w=dot(h,vec3(.4,.4,.2)),cut=texture2D(tMask,p).g*step(p.x,.27),sap=clamp((h.r-h.g*4.)*10.,0.,1.);\n"+
        "  hand=h*(I*vec3(1.,.96,.87)*2.1+N*vec3(1.,.93,.82)*(.05+1.25*sap))+Nc*cut*(.34+.44*w)*vec3(.92,.70,.44);\n"+
        "  float fog=exp(-dot(d,d)*16.)*.0062+exp(-dot(d,d)*5.)*.0010;hand+=fog*beam.z*vec3(.95,.98,1.)*(.55+.9*texture2D(tGrain,p*vec2(.35,.2)+grainO.y*.02).r)*(1.-z*.8);\n"+
        " }\n"+
        " c=hand;\n"+
        " if(fire.x>.002)c+=sq(texture2D(tF1,p).rgb)*fire.x;\n"+
        " if(nearCut>.5)c+=sq(texture2D(tNear,p).rgb)*fire.y;else if(fire.y>.002)c+=sq(texture2D(tF2,p).rgb)*fire.y;\n"+
        " vec2 m=texture2D(tMask,p).gb;float occ=nearCut>.5?m.y:m.x;\n"+
        " occ*=step(.27,p.x);float L=0.;if(rise.y>.002)L+=flame(p,box1,rise.xy,0);if(rise.w>.002)L+=flame(p,box2,rise.zw,1)*(1.-occ);\n"+
        " L=max(0.,L-.035);vec3 f=1.-exp(-vec3(L*5.4,L*L*4.2+L*.55,L*L*L*2.3+L*.02));f.b*=.86;\n"+
        " // halation: light that bounced in the film base, red before anything else\n"+
        " vec2 g1=(p-(box1.xy+box1.zw)*.5-vec2(0.,.03))*asp,g2=(p-(box2.xy+box2.zw)*.5-vec2(0.,.03))*asp;\n"+
        " float a1=exp(-dot(g1*vec2(1.25,.8),g1*vec2(1.25,.8))*26.),a2=exp(-dot(g2*vec2(1.25,.8),g2*vec2(1.25,.8))*26.);\n"+
        " float b1=exp(-dot(g1,g1)*4.5),b2=exp(-dot(g2,g2)*4.5);\n"+
        " vec3 hal=(a1*glow.x+a2*glow.y)*vec3(.13,.034,.006)+(b1*glow.x+b2*glow.y)*vec3(.015,.0052,.0014);\n"+
        " c+=hal*(1.-.55*occ);c+=f*1.5;c*=fire.w;\n"+
        " vec2 v=(s-.5)*vec2(1.,.9);c*=1.-.88*smoothstep(.24,.76,length(v)*1.2)*(1.-.6*f.r);\n"+
        " // print: soft shoulder, crushed toe, blacks a touch cold\n"+
        " c=1.-exp(-c*1.75);c=mix(c,c*c*(3.-2.*c),.35);float l=dot(c,vec3(.3,.59,.11));c=mix(vec3(l),c,.86);\n"+
        " c=pow(max(c-.0045,0.),vec3(1./2.08,1./2.11,1./2.11));\n"+
        " c+=vec3(.004,.006,.008);\n"+
        " float n=texture2D(tGrain,(gl_FragCoord.xy+grainO*256.)/256.).r-.5,n2=texture2D(tGrain,(gl_FragCoord.yx*.53+grainO.yx*256.)/256.).r-.5;\n"+
        " l=dot(c,vec3(.34,.5,.16));c+=(n*.8+n2*.3)*grainA*(.035+.24*sqrt(max(l,0.))*(1.-l*.8))*vec3(1.05,1.,.98);\n"+
        " gl_FragColor=vec4(c,1.);}\n";
}
