package gg.gore.client.performance.p06.beacon;

import java.util.*;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.extensibility.*;

/** Optional late marker mixin; patch only the proven second begin/end range. */
public final class BeaconShellPlugin implements IMixinConfigPlugin,Opcodes {
    static final String MC="net/minecraft/unmapped/";
    static final String TARGET=MC+"C_42182049",BUFFER=MC+"C_93396801",TES=MC+"C_96603444";
    static final String HELPER="gg/gore/client/performance/p06/beacon/BeaconShellRuntime";
    static final String DESC="(L"+BUFFER+";DDDIIDDFFF)Z";
    static final String BE_PIN="83adf3ceb0ac95ab01ca9299754f2514590fa34540a46a7177d3c7698beb75cf";
    static final String STANDARD_PIN="b17f174d3aa2e344e042ab4d0a646dc58668d8174f5568eaffe56a881cd4a6af";
    static final String FULL_PIN="58e39a17c22cfafd539ae37b85201a800373c781d3992fdbf8b9d29c17e07ed6";
    static final String STANDARD_WEATHER_PIN="9f33914f8a24113f566be50f59f9100cdf37cb119cb040def4b7b833403ae0f5";
    static final String FULL_WEATHER_PIN="0ab81434c28bfe8fa748e91b15f8df58a079092f4e3612d91de1d710ebb300f7";
    public void onLoad(String p){}
    public String getRefMapperConfig(){return null;}
    public boolean shouldApplyMixin(String target,String mixin){
        return (target.equals(TARGET.replace('/','.'))||target.equals(BUFFER.replace('/','.')))
                &&BeaconShellGuard.preflight();
    }
    public void acceptTargets(Set<String> mine,Set<String> others){}
    public List<String> getMixins(){return null;}
    public void preApply(String name,ClassNode node,String mixin,IMixinInfo info){}
    public void postApply(String name,ClassNode node,String mixin,IMixinInfo info){
        if(!BeaconShellGuard.archiveAllowed())return;
        try{
            if(BUFFER.equals(node.name)){
                String actual=BeaconShellShape.digest(node);
                boolean match=BeaconShellGuard.full()
                        ?FULL_PIN.equals(actual)||FULL_WEATHER_PIN.equals(actual)
                        :STANDARD_PIN.equals(actual)||STANDARD_WEATHER_PIN.equals(actual);
                BeaconShellGuard.bufferVerified(match);
                if(!match)System.err.println("[Gore beacon shell] buffer fingerprint rejected: "+actual
                        +" version="+node.version+" signature="+node.signature+" interfaces="+node.interfaces);
                return;
            }
            if(!TARGET.equals(node.name))return;
            String actual=BeaconShellShape.digest(node);
            if(!BE_PIN.equals(actual)){
                System.err.println("[Gore beacon shell] renderer fingerprint rejected: "+actual
                        +" version="+node.version+" signature="+node.signature);
                return;
            }
            for(MethodNode m:node.methods)if(m.name.equals("m_03541616")&&m.desc.equals("(L"+MC+"C_92307791;DDDFI)V")){
                weave(m);
                BeaconShellGuard.markBeaconWoven();
                return;
            }
        }catch(Exception|LinkageError rejected){
            System.err.println("[Gore beacon shell] owner rejected: "+rejected.getMessage());
        }
    }
    private static AbstractInsnNode prev(AbstractInsnNode n){
        do{n=n.getPrevious();}while(n!=null&&n.getOpcode()<0);return n;
    }
    private static boolean load(AbstractInsnNode n,int slot){
        return n instanceof VarInsnNode&&n.getOpcode()==ALOAD&&((VarInsnNode)n).var==slot;
    }
    private static void require(boolean b){if(!b)throw new IllegalArgumentException("beacon slice changed");}
    static void weave(MethodNode m){
        int begins=0,ends=0,vertices=0;
        AbstractInsnNode start=null,stop=null;
        for(AbstractInsnNode n:m.instructions)if(n instanceof MethodInsnNode){
            MethodInsnNode q=(MethodInsnNode)n;
            if(q.owner.equals(BUFFER)&&q.name.equals("m_90389466")&&q.desc.equals("(IL"+MC+"C_26773790;)V")){
                if(++begins==2){start=prev(prev(prev(q)));require(load(start,12));}
            }
            if(q.owner.equals(BUFFER)&&q.name.equals("m_27858740")&&q.desc.equals("()V"))vertices++;
            if(q.owner.equals(TES)&&q.name.equals("m_70070273")&&q.desc.equals("()V")){
                if(++ends==2){stop=prev(q);require(load(stop,11));}
            }
        }
        require(begins==2&&ends==2&&vertices==32&&start!=null&&stop!=null);
        int sliceVertices=0;
        for(AbstractInsnNode n=start;n!=stop;n=n.getNext()){
            require(n!=null&&!(n instanceof JumpInsnNode)&&!(n instanceof TableSwitchInsnNode)&&!(n instanceof LookupSwitchInsnNode));
            if(n instanceof MethodInsnNode){
                MethodInsnNode q=(MethodInsnNode)n;require(q.owner.equals(BUFFER));
                if(q.name.equals("m_27858740"))sliceVertices++;
            }
        }
        require(sliceVertices==16);
        // Original bytecode remains intact. The helper either commits all 16
        // vertices or returns false before touching the buffer.
        InsnList p=new InsnList();p.add(new VarInsnNode(ALOAD,12));
        for(int i:new int[]{2,4,6})p.add(new VarInsnNode(DLOAD,i));
        for(int i:new int[]{14,17})p.add(new VarInsnNode(ILOAD,i));
        for(int i:new int[]{45,47})p.add(new VarInsnNode(DLOAD,i));
        for(int i:new int[]{22,23,24})p.add(new VarInsnNode(FLOAD,i));
        p.add(new MethodInsnNode(INVOKESTATIC,HELPER,"tryEmit",DESC,false));
        LabelNode done=new LabelNode();p.add(new JumpInsnNode(IFNE,done));
        m.instructions.insertBefore(start,p);m.instructions.insertBefore(stop,done);
        m.maxStack=Math.max(m.maxStack,16);
    }
}
