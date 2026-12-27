package gg.gore.client.performance;

import java.lang.ref.WeakReference;

/** Ownership only; no GL calls. A context token is captured when a query batch is recorded. */
final class TerrainLifetime {
    enum Decision { IGNORE, DEFER, FORGET, DELETE }
    private Thread thread;
    private final WeakReference<Object> none = new WeakReference<>(null);
    private WeakReference<Object> world=none, generation=none;
    private boolean retiring;

    boolean active() { return thread != null; }
    boolean onOwner() { return !active() || Thread.currentThread()==thread; }
    boolean matches(Object live) { return live!=null && !retiring && live==world.get(); }
    boolean claim(Object live) {
        if (live==null || !onOwner() || retiring) return false;
        if (active()) return matches(live);
        thread=Thread.currentThread();
        world=new WeakReference<>(live);
        return true;
    }
    boolean record(Object token) {
        if (!active() || !onOwner() || retiring || token==null) return false;
        if (generation.get()!=token) generation=new WeakReference<>(token);
        return true;
    }
    boolean current(Object token) { return token!=null && generation.get()==token; }
    Decision detach(Object token, boolean names) {
        if (!active() || !onOwner()) return Decision.IGNORE;
        world=none;
        retiring=true;
        if (names && token==null) return Decision.DEFER;
        Decision result=names && current(token) ? Decision.DELETE : Decision.FORGET;
        generation=none;
        thread=null;
        retiring=false;
        return result;
    }
}
