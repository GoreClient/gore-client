package dev.goreclient.port1710.studio;

import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Budget for one of vanilla's two newest-first chat lists. No extra archive or
 * copies of the messages. Counts rendered rows separately from original records.
 * Checked only on writes; the render path does not weigh the history.
 */
public final class ChatScrollback<T> {
    public static final int RECORDS=5000, ROWS=10000, TEXT_BUDGET=1024*1024;
    private static final int COMPONENT_WEIGHT=64;
    private final int limit;
    private int measuredSize=-1;
    private long total;

    public ChatScrollback(int limit){this.limit=limit;}

    public static int count(int previous,int contentLength){
        return (int)Math.min(TEXT_BUDGET+1L,(long)previous+Math.max(0,contentLength)+COMPONENT_WEIGHT);
    }

    public static boolean replaceOnInsert(boolean extended,boolean reflow){
        // A replay adds every record again. One that removed itself first would be gone for good.
        return !reflow;
    }

    private int charge(T entry,ToIntFunction<T> weigh){
        return Math.max(1,Math.min(TEXT_BUDGET+1,weigh.applyAsInt(entry)));
    }

    public boolean append(List<T> list,int index,T entry,ToIntFunction<T> weigh){
        // Vanilla can remove a keyed message or re-wrap/clear rows between writes.
        // Recount only after a size change we did not own, using the live list.
        if(measuredSize!=list.size()){
            total=0;
            for(T existing:list)total+=charge(existing,weigh);
        }
        int added=charge(entry,weigh);
        list.add(index,entry);
        total+=added;
        boolean trimmed=false;
        // Preserve at least the last (newest) message even if it alone is over
        // budget. It cannot extend the lifetime of any older history.
        while(list.size()>1&&(list.size()>limit||total>TEXT_BUDGET)){
            total-=charge(list.remove(list.size()-1),weigh);
            trimmed=true;
        }
        measuredSize=list.size();
        return trimmed;
    }

    public static void trim(List<?> list,int limit){
        while(list.size()>limit)list.remove(list.size()-1);
    }
}
