package gg.gore.client.performance.cloud;

import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import static gg.gore.client.performance.cloud.CloudReplayGate.*;

/** Preimage-bound two-pass shortcut. Keep source loops as the fallback. */
public final class CloudReplayPlugin implements IMixinConfigPlugin, Opcodes {
    static final String HELPER = "gg/gore/client/performance/cloud/FancyTileReplay";
    static final String ARGS = "(JL"+TESS+";L"+BUILDER+";IIIF)";
    public void onLoad(String packageName) {}
    public String getRefMapperConfig() { return null; }
    public List<String> getMixins() { return null; }
    public void acceptTargets(Set<String> mine, Set<String> others) {}
    public boolean shouldApplyMixin(String target, String mixin) {
        String n = target.replace('.','/');
        return (n.equals(WORLD)||n.equals(BUILDER)||n.equals(TESS)||n.equals(UPLOADER)) && enable();
    }
    public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        try {
            if (!sameMethods(node,take(node.name))) { reject(node.name); return; }
            if (WORLD.equals(node.name)) weave(find(node,"m_26560538","(FI)V"));
            accept(node.name);
        } catch (RuntimeException | LinkageError mismatch) { reject(node.name); }
    }

    private static MethodNode find(ClassNode c, String name, String desc) {
        MethodNode result = null;
        for (MethodNode m : c.methods) if (name.equals(m.name) && desc.equals(m.desc)) {
            if (result!=null) throw new IllegalArgumentException("duplicate target");
            result=m;
        }
        return result;
    }
    // Serialize a copy with a new constant pool, preserving branch destinations,
    // constants, type descriptors, access, invoke kinds and switch cases. Never
    // reset the live labels. Ignore source lines, frames and computed maxes.
    private static byte[] code(MethodNode m) {
        if (!m.tryCatchBlocks.isEmpty()) throw new IllegalArgumentException("unexpected handler");
        ClassWriter out = new ClassWriter(0);
        out.visit(V1_8, ACC_PUBLIC, "CloudShape", null, "java/lang/Object", null);
        MethodVisitor v = out.visitMethod(m.access,m.name,m.desc,null,null);
        Map<LabelNode,LabelNode> labels = new IdentityHashMap<>();
        for (AbstractInsnNode n : m.instructions)
            if (n instanceof LabelNode) labels.put((LabelNode)n,new LabelNode());
        v.visitCode();
        for (AbstractInsnNode n : m.instructions)
            if (n instanceof LabelNode || n.getOpcode()>=0) n.clone(labels).accept(v);
        v.visitMaxs(0,0);
        v.visitEnd();
        out.visitEnd();
        return out.toByteArray();
    }
    static boolean sameMethods(ClassNode actual, byte[] originalBytes) {
        if (originalBytes == null) return false;
        ClassNode original = new ClassNode();
        new ClassReader(originalBytes).accept(original,ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!original.name.equals(actual.name) || !original.superName.equals(actual.superName)) return false;
        int checked=0;
        for (MethodNode expected : original.methods) {
            if (WORLD.equals(original.name) && !(expected.name.equals("m_26560538") && expected.desc.equals("(FI)V"))) continue;
            MethodNode m = find(actual,expected.name,expected.desc);
            if (m==null || !Arrays.equals(code(expected),code(m))) return false;
            ++checked;
        }
        return checked == (WORLD.equals(actual.name)?1:BUILDER.equals(actual.name)?35:TESS.equals(actual.name)?5:UPLOADER.equals(actual.name)?2:0);
    }
    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("cloud slice mismatch");
    }
    private static AbstractInsnNode prev(AbstractInsnNode n) {
        do { n=n.getPrevious(); } while (n!=null && n.getOpcode()<0);
        return n;
    }
    private static InsnList call(int token, String method, String ret) {
        InsnList p = new InsnList();
        p.add(new VarInsnNode(LLOAD,token));
        p.add(new VarInsnNode(ALOAD,4));
        p.add(new VarInsnNode(ALOAD,5));
        for (int slot=38;slot<=40;slot++) p.add(new VarInsnNode(ILOAD,slot));
        p.add(new VarInsnNode(FLOAD,14));
        p.add(new MethodInsnNode(INVOKESTATIC,HELPER,method,ARGS+ret,false));
        return p;
    }

    // Only called for the exact verified method. No live changes until all
    // anchors and branch destinations are checked and all insertions prepared.
    static void weave(MethodNode m) {
        require(m!=null && m.maxLocals>=46 && m.maxLocals<65533 && m.tryCatchBlocks.isEmpty());
        MethodInsnNode scale=null, begin=null, end=null;
        int masks=0, vertices=0;
        for (AbstractInsnNode n : m.instructions) if (n instanceof MethodInsnNode) {
            MethodInsnNode c=(MethodInsnNode)n;
            if (c.owner.equals("net/minecraft/unmapped/C_37925375") && c.name.equals("m_77345436") && c.desc.equals("(FFF)V")) {
                require(scale==null && begin==null); scale=c;
            } else if (c.owner.equals("net/minecraft/unmapped/C_37925375") && c.name.equals("m_61633217") && c.desc.equals("(ZZZZ)V")) {
                require(scale!=null && begin==null); ++masks;
            } else if (c.owner.equals(BUILDER) && c.name.equals("m_90389466") && c.desc.equals("(IL"+FORMAT+";)V")) {
                require(begin==null && scale!=null && masks==4); begin=c;
            } else if (c.owner.equals(TESS) && c.name.equals("m_70070273") && c.desc.equals("()V")) {
                require(begin!=null && end==null && vertices==24); end=c;
            } else if (begin!=null && end==null) {
                require(c.owner.equals(BUILDER) && c.getOpcode()==INVOKEVIRTUAL);
                if (c.name.equals("m_27858740") && c.desc.equals("()V")) ++vertices;
            }
        }
        require(scale!=null && begin!=null && end!=null);
        AbstractInsnNode load=prev(end);
        require(load instanceof VarInsnNode && load.getOpcode()==ALOAD && ((VarInsnNode)load).var==4);
        int token=m.maxLocals;
        InsnList init=new InsnList();
        init.add(new VarInsnNode(ALOAD,0));
        init.add(new MethodInsnNode(INVOKESTATIC,HELPER,"open","(L"+WORLD+";)J",false));
        init.add(new VarInsnNode(LSTORE,token));
        LabelNode done=new LabelNode();
        InsnList replay=call(token,"replay","Z");
        replay.add(new JumpInsnNode(IFNE,done));
        InsnList capture=call(token,"capture","V");
        capture.add(done);
        m.instructions.insert(scale,init);
        m.instructions.insert(begin,replay);
        m.instructions.insertBefore(load,capture);
        m.maxLocals=token+2;
        m.maxStack=Math.max(m.maxStack,8);
    }
}
