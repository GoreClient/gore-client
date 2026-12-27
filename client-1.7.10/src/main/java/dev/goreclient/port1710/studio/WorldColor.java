package dev.goreclient.port1710.studio;

import java.lang.ref.WeakReference;
import org.lwjgl.opengl.GL20;

/** Optional world-only pass, with the options and grey weights of OneClient's ColorSaturation (own code). Runs before the HUD using the current context's texture. */
final class WorldColor {
    private static final String FRAGMENT =
        "#version 120\nuniform sampler2D scene; uniform float strength; uniform float light; uniform vec4 grade;\n" +
        "void main(){ vec4 src=texture2D(scene,gl_TexCoord[0].st);" +
        "vec3 c=src.rgb*light;" +
        "c=mix(vec3(dot(c,vec3(0.3,0.59,0.11))),c,strength);" +
        "vec3 axis=vec3(0.57735026919);" +
        "c=c*grade.x+cross(axis,c)*grade.y+axis*dot(axis,c)*(1.0-grade.x);" +
        "c=(c-vec3(0.5))*grade.z+vec3(0.5+grade.w);" +
        "gl_FragColor=vec4(clamp(c,0.0,1.0),1.0);}";
    private WeakReference<Object> owner = new WeakReference<>(null);
    private int program, strength, light, grade;
    private int lastHue=Integer.MIN_VALUE;
    private float cosine,sine;

    static boolean enabled(){
        StudioConfig.Mod m=StudioConfig.Mod.WORLD_COLOR;
        return m.enabled&&(m.get(0)!=100||m.get(1)!=0||m.get(2)!=100||m.get(3)!=0||m.get(4)!=100);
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
                if (GL20.glGetShaderi(fragment, GL20.GL_COMPILE_STATUS) == 0) return false;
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
        return true;
    }
}
