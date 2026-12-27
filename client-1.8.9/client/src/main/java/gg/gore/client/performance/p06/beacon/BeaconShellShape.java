package gg.gore.client.performance.p06.beacon;

import java.security.MessageDigest;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/** Fingerprint the transformed class before the shell shortcut is inserted. */
public final class BeaconShellShape implements Opcodes {
    static final String BUFFER="net/minecraft/unmapped/C_93396801";
    private static final String BEACON="net/minecraft/unmapped/C_42182049";
    private static final String WEATHER="gg/gore/client/weathergeometry/mixin/WeatherGeometryBufferAccess";
    private static final String PARTICLE="gg/gore/client/mixin/ParticleBufferAccess";
    private static final String CELERITAS="org/taumc/celeritas/mixin/core/TessellatorAccessor";
    public static String digest(ClassNode source) throws Exception {
        ClassWriter copy=new ClassWriter(0);
        source.accept(copy);
        ClassNode c=new ClassNode();
        new ClassReader(copy.toByteArray()).accept(c,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        // Weather-on has its own full-class pin: no accessors or interfaces
        // are omitted from either fingerprint.
        boolean weather=c.name.equals(BUFFER)&&c.interfaces.contains(WEATHER);
        if(c.name.equals(BEACON)){
            // The empty Java 8 marker upgrades the original Java 6 class.
            // Only the two observed versions are equivalent for this exact owner.
            if(c.version!=V1_6&&c.version!=V1_8)throw new IllegalArgumentException("beacon class version changed");
            c.version=V1_6;
        }else if(c.name.equals(BUFFER)){
            // The pinned Mixin TargetClassContext applies the merged class
            // Signature AFTER plugin postApply. The original buffer has no
            // Signature; final captures have Object + exact added interfaces.
            // Reconstruct that exact known signature only, never drop it or
            // normalize arbitrary interfaces/generic signatures.
            List<String> expected=new ArrayList<>();
            if(weather)expected.add(WEATHER);
            expected.add(PARTICLE);
            boolean full=c.interfaces.contains(CELERITAS);
            if(full)expected.add(CELERITAS);
            if(!"java/lang/Object".equals(c.superName)||!expected.equals(c.interfaces)
                    ||c.version!=(full?V21:V1_8))throw new IllegalArgumentException("buffer class boundary changed");
            StringBuilder signature=new StringBuilder("Ljava/lang/Object;");
            for(String itf:expected)signature.append('L').append(itf).append(';');
            String finalized=signature.toString();
            if(c.signature!=null&&!finalized.equals(c.signature))
                throw new IllegalArgumentException("buffer class signature changed");
            c.signature=finalized;
        }else throw new IllegalArgumentException("unexpected owner");
        int count=0;String session=null;
        for(MethodNode m:c.methods){
            // Derived verifier metadata and debug information are not code.
            m.maxStack=0;m.maxLocals=0;
            for(List<AnnotationNode> list:Arrays.asList(m.visibleAnnotations,m.invisibleAnnotations)){
                if(list==null)continue;
                for(AnnotationNode a:list)if(a.desc.equals("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;")){
                    for(int i=0;i<a.values.size();i+=2)if(a.values.get(i).equals("sessionId")){
                        String id=(String)a.values.get(i+1);
                        if(!id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")||(session!=null&&!session.equals(id)))
                            throw new IllegalArgumentException("mixin session changed");
                        session=id;a.values.set(i+1,"00000000-0000-0000-0000-000000000000");count++;
                    }
                }
            }
        }
        if(count!=(c.name.equals(BUFFER)?(weather?8:7):0))throw new IllegalArgumentException("unexpected mixin count");
        ClassWriter writer=new ClassWriter(0);c.accept(writer);
        StringBuilder hex=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(writer.toByteArray()))
            hex.append(Character.forDigit((b&255)>>>4,16)).append(Character.forDigit(b&15,16));
        return hex.toString();
    }
}
