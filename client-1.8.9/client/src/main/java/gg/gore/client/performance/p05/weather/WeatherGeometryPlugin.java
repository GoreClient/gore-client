package gg.gore.client.performance.p05.weather;

import java.util.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Two guarded basic-block shortcuts. Never remove the original instructions. */
public final class WeatherGeometryPlugin implements IMixinConfigPlugin, Opcodes {
    static final String TARGET="net/minecraft/unmapped/C_03140863";
    static final String BUFFER="net/minecraft/unmapped/C_93396801";
    static final String HELPER="gg/gore/client/performance/p05/weather/WeatherGeometryRuntime";
    static final String DESCRIPTOR="(L"+TARGET+";L"+BUFFER+";ZIIIIDDDDDFII)Z";
    private static final String EXACT="c921fbda94515eca0e85394db4a1224e0420036b295bac9d0a412f76012569c2";
    public void onLoad(String p){}
    public String getRefMapperConfig(){return null;}
    public boolean shouldApplyMixin(String target,String mixin){
        return (target.equals(TARGET.replace('/','.'))||target.equals(BUFFER.replace('/','.')))
                && WeatherGeometryGuard.preflight();
    }
    public void acceptTargets(Set<String> mine,Set<String> others){}
    public List<String> getMixins(){return null;}
    public void preApply(String name,ClassNode node,String mixin,IMixinInfo info){}
    public void postApply(String name,ClassNode node,String mixin,IMixinInfo info){
        if(!TARGET.equals(node.name)||!WeatherGeometryGuard.allowed())return;
        for(MethodNode m:node.methods)if(m.name.equals("m_14692088")&&m.desc.equals("(F)V")){
            try {
                if(!EXACT.equals(WeatherGeometryShape.digest(m)))return;
                weave(m);
            } catch(IllegalArgumentException mismatch) {
                // No edits before all shape checks succeed.
                System.err.println("[Gore weather geometry] rejected owner: "+mismatch.getMessage());
            }
            return;
        }
    }
    private static AbstractInsnNode previous(AbstractInsnNode n){do{n=n.getPrevious();}while(n!=null&&n.getOpcode()<0);return n;}
    private static boolean call(AbstractInsnNode n,String name,String desc){
        if(!(n instanceof MethodInsnNode))return false;
        MethodInsnNode m=(MethodInsnNode)n;return BUFFER.equals(m.owner)&&name.equals(m.name)&&desc.equals(m.desc);
    }
    private static boolean load(AbstractInsnNode n,int slot){return n instanceof VarInsnNode&&n.getOpcode()==ALOAD&&((VarInsnNode)n).var==slot;}
    static void require(boolean b){if(!b)throw new IllegalArgumentException("weather slice changed");}
    public static void weave(MethodNode m){
        List<AbstractInsnNode> vertices=new ArrayList<>(),ends=new ArrayList<>();
        for(AbstractInsnNode n:m.instructions){
            if(call(n,"m_07150154","(DDD)L"+BUFFER+";"))vertices.add(n);
            if(call(n,"m_27858740","()V"))ends.add(n);
        }
        require(vertices.size()==8&&ends.size()==8);
        AbstractInsnNode[] first=new AbstractInsnNode[2],last=new AbstractInsnNode[2];
        for(int v=0;v<2;v++){
            AbstractInsnNode s=vertices.get(v*4);
            for(int i=0;i<16&&!load(s,9);i++)s=previous(s);
            require(load(s,9));
            first[v]=s;last[v]=ends.get(v*4+3);
            // No control flow or non-buffer call inside either exact slice.
            Map<String,Integer> calls=new HashMap<>();
            for(AbstractInsnNode n=s;;n=n.getNext()){
                require(n!=null);
                if(n instanceof MethodInsnNode){
                    MethodInsnNode x=(MethodInsnNode)n;require(x.owner.equals(BUFFER));
                    String k=x.name+x.desc;calls.put(k,calls.getOrDefault(k,0)+1);
                }
                require(!(n instanceof JumpInsnNode)&&!(n instanceof TableSwitchInsnNode)&&!(n instanceof LookupSwitchInsnNode));
                if(n==last[v])break;
            }
            require(calls.size()==5&&calls.values().stream().allMatch(n->n==4));
        }
        for(int v=0;v<2;v++){
            InsnList p=new InsnList();
            LabelNode fallback=new LabelNode();
            // The camera-center direction can be NaN in ordinary weather.
            // Reject it before loading the long helper argument list.
            for(int slot:new int[]{24,26}){
                p.add(new VarInsnNode(DLOAD,slot));p.add(new VarInsnNode(DLOAD,slot));
                p.add(new InsnNode(DCMPG));p.add(new JumpInsnNode(IFNE,fallback));
            }
            p.add(new VarInsnNode(ALOAD,0));p.add(new VarInsnNode(ALOAD,9));p.add(new InsnNode(v==0?ICONST_0:ICONST_1));
            for(int slot:new int[]{22,21,30,31})p.add(new VarInsnNode(ILOAD,slot));
            for(int slot:new int[]{24,26,34})p.add(new VarInsnNode(DLOAD,slot));
            if(v==0){p.add(new InsnNode(DCONST_0));p.add(new InsnNode(DCONST_0));}
            else{p.add(new VarInsnNode(DLOAD,36));p.add(new VarInsnNode(DLOAD,38));}
            p.add(new VarInsnNode(FLOAD,v==0?41:45));p.add(new VarInsnNode(ILOAD,v==0?43:47));p.add(new VarInsnNode(ILOAD,v==0?44:48));
            p.add(new MethodInsnNode(INVOKESTATIC,HELPER,"tryEmit",DESCRIPTOR,false));
            LabelNode done=new LabelNode();p.add(new JumpInsnNode(IFNE,done));
            p.add(fallback);
            m.instructions.insertBefore(first[v],p);m.instructions.insert(last[v],done);
        }
        m.maxStack=Math.max(m.maxStack,20);
    }
}
