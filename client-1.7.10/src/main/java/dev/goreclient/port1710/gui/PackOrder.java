package dev.goreclient.port1710.gui;

import java.util.*;

/**
 * Pure order/rollback policy, including 1.7.10's silent fallback to no selected
 * packs when a resource reload rejects the attempted set.
 */
final class PackOrder<T> {
    enum Result { OK, SAME, MISSING, DUPLICATE, RESTORED, FAILED }
    interface Port<T> {
        List<T> selected();
        List<T> available();
        String name(T pack);
        void install(List<T> packs);
        void save();
    }
    private final Port<T> port;
    PackOrder(Port<T> port){this.port=port;}
    List<String> topFirst(){
        List<String> names=new ArrayList<>();
        for(T pack:port.selected())names.add(port.name(pack));
        Collections.reverse(names);
        return names;
    }
    private void activate(List<T> packs){
        port.install(new ArrayList<>(packs));
        if(!port.selected().equals(packs))throw new IllegalStateException("Resource reload rejected");
        port.save();
    }
    Result apply(List<String> names){
        if(names.size()>512||names.contains("")||new HashSet<>(names).size()!=names.size())return Result.DUPLICATE;
        List<T> before=new ArrayList<>(port.selected());
        Map<String,T> known=new HashMap<>();
        for(T pack:port.available())if(known.put(port.name(pack),pack)!=null)return Result.DUPLICATE;
        List<T> next=new ArrayList<>(names.size());
        for(String name:names){
            T pack=known.get(name);
            if(pack==null||name==null)return Result.MISSING;
            next.add(pack);
        }
        Collections.reverse(next);
        if(before.equals(next))return Result.SAME;
        try{activate(next);return Result.OK;}
        catch(RuntimeException rejected){
            try {activate(before);return Result.RESTORED;}
            catch(RuntimeException alsoFailed){return Result.FAILED;}
        }
    }
}
