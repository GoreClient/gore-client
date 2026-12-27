package gg.gore.client.performance.p05.weather;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.objectweb.asm.tree.*;

/** Canonical bytecode identity, ignoring debug/frame nodes and Mixin's generated handler prefix. */
public final class WeatherGeometryShape {
    public static String digest(MethodNode m) {
        try {
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            List<AbstractInsnNode> ops=new ArrayList<>();
            Map<AbstractInsnNode,Integer> index=new IdentityHashMap<>();
            for(AbstractInsnNode i:m.instructions)if(i.getOpcode()>=0){index.put(i,ops.size());ops.add(i);}
            if(!m.tryCatchBlocks.isEmpty())throw new IllegalArgumentException("unexpected exception handlers");
            for(AbstractInsnNode i:ops){
                String s=Integer.toString(i.getOpcode());
                if(i instanceof VarInsnNode)s+=" "+((VarInsnNode)i).var;
                else if(i instanceof IntInsnNode)s+=" "+((IntInsnNode)i).operand;
                else if(i instanceof LdcInsnNode){Object x=((LdcInsnNode)i).cst;s+=" "+x.getClass().getName()+":"+x;}
                else if(i instanceof IincInsnNode){IincInsnNode x=(IincInsnNode)i;s+=" "+x.var+" "+x.incr;}
                else if(i instanceof FieldInsnNode){FieldInsnNode x=(FieldInsnNode)i;s+=" "+x.owner+"."+x.name+x.desc;}
                else if(i instanceof TypeInsnNode)s+=" "+((TypeInsnNode)i).desc;
                else if(i instanceof MethodInsnNode){
                    MethodInsnNode x=(MethodInsnNode)i;String n=x.name;
                    if(n.endsWith("gore$p05WeatherColumnTemperature"))n="gore$p05WeatherColumnTemperature";
                    if(n.endsWith("gore$p05WeatherBegin"))n="gore$p05WeatherBegin";
                    s+=" "+x.owner+"."+n+x.desc+" "+x.itf;
                }else if(i instanceof JumpInsnNode)s+=" ->"+target(index,((JumpInsnNode)i).label);
                else if(!(i instanceof InsnNode))throw new IllegalArgumentException("unexpected node "+i.getClass());
                hash.update((s+"\n").getBytes(StandardCharsets.UTF_8));
            }
            StringBuilder hex=new StringBuilder();for(byte b:hash.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString();
        }catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    private static int target(Map<AbstractInsnNode,Integer> index,AbstractInsnNode n){
        while(n!=null&&!index.containsKey(n))n=n.getNext();
        if(n==null)throw new IllegalArgumentException("empty branch target");return index.get(n);
    }
}
