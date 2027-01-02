package dev.goreclient.port1710.studio;

import java.lang.ref.WeakReference;
import org.lwjgl.opengl.GL20;

/** Optional world-only pass: color grading. Began with the options and grey weights of OneClient's ColorSaturation (own code). Runs before the HUD using the current context's texture. */
public final class WorldColor {
    private static final String FRAGMENT =
        "#version 120\nuniform sampler2D scene; uniform float strength; uniform float light; uniform vec4 grade; uniform vec4 tone; uniform vec4 gain;\n" +
        "void main(){ vec4 src=texture2D(scene,gl_TexCoord[0].st);" +
        "vec3 c=src.rgb*light*gain.rgb; vec3 grey=vec3(0.3,0.59,0.11);" +
        "c=mix(vec3(dot(c,vec3(0.3,0.59,0.11))),c,strength);" +
        // Pale colors get more of it than strong ones, so skin and grass do not glow.
        "float most=max(c.r,max(c.g,c.b)),least=min(c.r,min(c.g,c.b));" +
        "c=mix(vec3(dot(c,grey)),c,1.0+tone.y*(1.0-clamp(most-least,0.0,1.0)));" +
        "float bright=clamp(dot(c,grey),0.0,1.0),dark=1.0-bright;" +
        "c*=(1.0+tone.w*dark*dark*dark)*(1.0+tone.z*bright*bright*(3.0-2.0*bright));" +
        "vec3 axis=vec3(0.57735026919);" +
        "c=c*grade.x+cross(axis,c)*grade.y+axis*dot(axis,c)*(1.0-grade.x);" +
        "c=(c-vec3(0.5))*grade.z+vec3(0.5+grade.w);" +
        "c=pow(clamp(c,0.0,1.0),vec3(tone.x));" +
        "gl_FragColor=vec4(mix(c,c*0.78+vec3(0.12,0.115,0.125),gain.a),1.0);}";
    private WeakReference<Object> owner = new WeakReference<>(null);
    private int program, strength, light, grade, tone, gain;
    private int lastHue=Integer.MIN_VALUE;
    private float cosine,sine;

    static boolean enabled(){
        StudioConfig.Mod m=StudioConfig.Mod.WORLD_COLOR;
        return m.enabled&&look()!=0;
    }
    /** Ready looks. The first one changes nothing. In the order of the sliders. */
    public static final String[] LOOKS={"None","Vivid","Warm","Cold","Cinematic","Vintage","Bright","Black and white"};
    private static final int[][] LOOK={
        {100,0,100,0,100,100,0,0,0,0,0,0},{125,0,110,0,100,100,0,0,35,0,0,0},
        {105,0,105,0,100,100,40,5,10,0,0,0},{95,0,105,0,100,100,-40,0,10,0,0,0},
        {90,0,120,0,100,100,15,-5,15,-15,20,10},{80,0,95,0,105,105,30,10,0,-15,10,35},
        {110,0,100,0,105,120,0,0,15,0,40,0},{0,0,115,0,100,100,0,0,0,0,0,0}};
    /** The look the sliders make, or -1 for one of your own. */
    public static int look(){
        StudioConfig.Mod m=StudioConfig.Mod.WORLD_COLOR;
        next:for(int i=0;i<LOOK.length;i++){
            for(int k=0;k<LOOK[i].length;k++)if(m.get(k)!=LOOK[i][k])continue next;
            return i;
        }
        return -1;
    }
    public static void look(int which){
        for(int k=0;k<LOOK[which].length;k++)StudioConfig.Mod.WORLD_COLOR.fields[k].value=LOOK[which][k];
    }
    boolean active() { return program != 0; }

    void release(Object generation) {
        if (generation == null || program == 0) return;
        if (owner.get() == generation && program > 0) GL20.glDeleteProgram(program);
        owner.clear();
        program = 0;
    }

    boolean begin(Object generation, float value) {
        if (generation == null) return false;
        if (owner.get() != generation) {
            owner = new WeakReference<>(generation);
            program = 0;
        }
        if (program == 0) {
            program = -1;
            int fragment = GL20.glCreateShader(GL20.GL_FRAGMENT_SHADER);
            if (fragment == 0) return false;
            try {
                GL20.glShaderSource(fragment, FRAGMENT);
                GL20.glCompileShader(fragment);
                if (GL20.glGetShaderi(fragment, GL20.GL_COMPILE_STATUS) == 0) { System.err.println("[Gore] color grading: "+GL20.glGetShaderInfoLog(fragment, 2000)); return false; }
                int p = GL20.glCreateProgram();
                if (p == 0) return false;
                GL20.glAttachShader(p, fragment);
                GL20.glLinkProgram(p);
                if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == 0) {
                    GL20.glDeleteProgram(p);
                    return false;
                }
                program = p;
                strength = GL20.glGetUniformLocation(program, "strength");
                light=GL20.glGetUniformLocation(program,"light");
                grade=GL20.glGetUniformLocation(program,"grade");
                tone=GL20.glGetUniformLocation(program,"tone");
                gain=GL20.glGetUniformLocation(program,"gain");
            } finally {
                GL20.glDeleteShader(fragment);
            }
        }
        if (program < 0) return false;
        GL20.glUseProgram(program);
        GL20.glUniform1f(strength, value);
        StudioConfig.Mod m=StudioConfig.Mod.WORLD_COLOR;
        GL20.glUniform1f(light,m.get(4)/100f);
        if(lastHue!=m.get(1)){
            lastHue=m.get(1);
            cosine=(float)Math.cos(Math.toRadians(lastHue));
            sine=(float)Math.sin(Math.toRadians(lastHue));
        }
        GL20.glUniform4f(grade,cosine,sine,m.get(2)/100f,m.get(3)/100f);
        GL20.glUniform4f(tone,100f/m.get(5),m.get(8)/100f,m.get(9)/100f*.5f,m.get(10)/100f*(m.get(10)<0?.8f:1.5f));
        // Warm is more red and less blue, tint goes from green to pink. Grey keeps its brightness.
        float warm=m.get(6)/100f*.25f,pink=m.get(7)/100f*.2f,red=1+warm+pink*.5f,green=1-pink*.6f,blue=1-warm+pink*.5f,same=1/(red*.3f+green*.59f+blue*.11f);
        GL20.glUniform4f(gain,red*same,green*same,blue*same,m.get(11)/100f);
        return true;
    }
}
