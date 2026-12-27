package dev.goreclient.port1710.studio;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Whom to ask the cosmetics service about next. A big server lists hundreds of players and one
 * question holds 32, so players in sight go first and nobody is asked again before it is useful.
 */
final class LookQueue {
    static final int BATCH=32;
    private static final long SECOND=1_000_000_000L;
    static final long KNOWN=60*SECOND, NEAR=90*SECOND, FAR=150*SECOND;
    // Somebody who just appeared shares their look a few seconds later, so an early "nothing" is asked again soon.
    private static final long[] NEW={10*SECOND,10*SECOND,20*SECOND,40*SECOND};
    private static final int LIMIT=4096;
    private final Map<UUID,Long> asked=new HashMap<>();
    private final Map<UUID,Integer> misses=new HashMap<>();   // questions without a look while in sight
    private Set<UUID> sight=new LinkedHashSet<>();
    private boolean hurry;

    void clear(){asked.clear();misses.clear();sight=new LinkedHashSet<>();hurry=false;}
    void answered(Collection<UUID> ids,long now){
        if(asked.size()>LIMIT){asked.values().removeIf(then->now-then>=FAR);misses.keySet().retainAll(asked.keySet());}
        for(UUID id:ids){asked.put(id,now);if(sight.contains(id))misses.merge(id,1,Integer::sum);}
    }
    /** The last choice left people waiting, or found somebody new in sight. */
    boolean hurry(){return hurry;}

    List<UUID> next(long now,Collection<UUID> near,Collection<UUID> known,Collection<UUID> roster){
        List<List<UUID>> order=new ArrayList<>();
        for(int i=0;i<4;i++)order.add(new ArrayList<>());
        Set<UUID> seen=new LinkedHashSet<>(near);
        sight=new LinkedHashSet<>(seen);
        int close=seen.size(),index=0;
        seen.addAll(roster);
        for(UUID id:seen){
            boolean inSight=index++<close;
            Long then=asked.get(id);
            if(then==null){order.get(inSight?0:2).add(id);continue;}
            boolean found=known.contains(id);
            if(found||now-then>=FAR)misses.remove(id);
            int missed=misses.getOrDefault(id,0);
            if(now-then<(found?KNOWN:!inSight?FAR:missed<NEW.length?NEW[missed]:NEAR))continue;
            order.get(inSight||known.contains(id)?1:3).add(id);
        }
        order.get(1).sort((a,b)->Long.compare(asked.get(a)-now,asked.get(b)-now));
        order.get(3).sort((a,b)->Long.compare(asked.get(a)-now,asked.get(b)-now));
        List<UUID> batch=new ArrayList<>(BATCH);
        int waiting=0;
        for(List<UUID> part:order)for(UUID id:part){if(batch.size()<BATCH)batch.add(id);else waiting++;}
        hurry=waiting>0||!order.get(0).isEmpty();
        return batch;
    }
}
