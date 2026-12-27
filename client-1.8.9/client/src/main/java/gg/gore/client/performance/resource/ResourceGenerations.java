package gg.gore.client.performance.resource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Render-owner transaction prototype. All handles in a generation must be created through its registrar. */
public final class ResourceGenerations {
    public interface Handle { void destroy(); }
    public interface Fence { boolean signalled(); void destroy(); }
    public interface Device {
        void upload(ResourcePreparation.Prepared prepared, Registrar registrar) throws IOException;
        /** Insert after all previous render and upload commands. No synchronous GPU wait. */
        Fence fence();
    }

    private static final class Generation {
        final long id;
        final ResourcePreparation.Prepared prepared;
        final List<Handle> handles = new ArrayList<>();
        final java.util.Map<String, Handle> bindings = new java.util.HashMap<>();
        int references;
        Fence fence;
        Generation(long id, ResourcePreparation.Prepared prepared) { this.id = id; this.prepared = prepared; }
    }

    /** Lease must outlive any CPU worker use of artifact views; workers must not submit retired GL handles. */
    public final class Lease implements AutoCloseable {
        private Generation generation;
        private Lease(Generation generation) { this.generation = generation; }
        public synchronized long id() { return active().id; }
        public synchronized java.nio.ByteBuffer artifact(String path) { return active().prepared.artifact(path); }
        /** Only the render owner may resolve a live device binding, during this generation's render boundary. */
        public synchronized <T extends Handle> T handle(String name, Class<T> type) {
            owner();
            Generation generation = active();
            if (!isCurrent(generation.id)) throw new IllegalStateException("retired device binding");
            return type.cast(generation.bindings.get(name));
        }
        private Generation active() { if (generation == null) throw new IllegalStateException("lease closed"); return generation; }
        @Override public synchronized void close() {
            if (generation != null) {
                synchronized (ResourceGenerations.this) { generation.references--; }
                generation = null;
            }
        }
    }

    /** CPU budget is in ResourcePreparation; GPU bytes and handle counts are separately bounded here. */
    public final class Registrar {
        private final Generation generation;
        private boolean sealed;
        private Registrar(Generation generation) { this.generation = generation; }
        /** Reserve before creating a handle; creator must clean up its own partially-created handle on failure. */
        public <T extends Handle> T create(String name, long bytes, java.util.function.Supplier<T> creator) throws IOException {
            owner();
            if (sealed) throw new IllegalStateException("sealed registrar");
            Objects.requireNonNull(name);
            if (generation.bindings.containsKey(name)) throw new IOException("duplicate resource device binding");
            if (bytes < 0 || bytes > byteLimit - gpuBytes || handleCount == handleLimit) throw new IOException("resource device budget exceeded");
            T handle = Objects.requireNonNull(creator.get(), "null resource handle");
            generation.handles.add(new Handle() {
                @Override public void destroy() { handle.destroy(); gpuBytes -= bytes; handleCount--; }
            });
            gpuBytes += bytes; handleCount++;
            peakGpuBytes = Math.max(gpuBytes, peakGpuBytes);
            generation.bindings.put(name, handle);
            return handle;
        }
    }

    private final Thread owner = Thread.currentThread();
    private final Device device;
    private final long byteLimit;
    private final int handleLimit, retiredLimit;
    private long requested, gpuBytes, peakGpuBytes;
    private int handleCount;
    private Generation current;
    private final List<Generation> retired = new ArrayList<>();
    private boolean closing;

    public ResourceGenerations(Device device, long byteLimit, int handleLimit, int retiredLimit) {
        if (byteLimit < 0 || handleLimit < 0 || retiredLimit < 1) throw new IllegalArgumentException("invalid device cap");
        this.device = Objects.requireNonNull(device); this.byteLimit = byteLimit;
        this.handleLimit = handleLimit; this.retiredLimit = retiredLimit;
    }
    private void owner() { if (Thread.currentThread() != owner) throw new IllegalStateException("render owner required"); }

    /** Request IDs are monotonically increasing; a newer request supersedes previous candidate output. */
    public synchronized long request() {
        if (closing) throw new IllegalStateException("resource owner closing");
        return requested = Math.addExact(requested, 1);
    }
    public synchronized Lease acquire() {
        if (current == null || closing) throw new IllegalStateException("no active resource generation");
        current.references++;
        return new Lease(current);
    }
    public synchronized boolean isCurrent(long id) { return !closing && current != null && current.id == id; }

    /** Takes ownership of prepared on every outcome. Call only at a render boundary. */
    public boolean publish(long id, ResourcePreparation.Prepared prepared) throws IOException {
        owner(); Objects.requireNonNull(prepared);
        synchronized (this) {
            if (closing || id != requested || id <= 0 || (current != null && id <= current.id) || retired.size() >= retiredLimit) {
                prepared.close(); return false;
            }
        }
        Generation candidate = new Generation(id, prepared);
        Registrar registrar = new Registrar(candidate);
        Fence oldFence = null;
        try {
            device.upload(prepared, registrar);
            registrar.sealed = true;
            synchronized (this) {
                if (!closing && id == requested) {
                    if (current != null) oldFence = Objects.requireNonNull(device.fence(), "null retirement fence");
                    Generation old = current;
                    current = candidate;
                    if (old != null) { old.fence = oldFence; retired.add(old); }
                    return true;
                }
            }
            retireFailed(candidate);
            return false;
        } catch (IOException | RuntimeException failure) {
            registrar.sealed = true;
            if (!retired.contains(candidate)) retireFailed(candidate);
            throw failure;
        }
    }

    private void retireFailed(Generation candidate) {
        // If no GPU handle exists, release CPU data immediately; otherwise wait for a fence.
        if (candidate.handles.isEmpty()) { candidate.prepared.close(); return; }
        retired.add(candidate);
        // Failed fence creation must retain resources, not destroy possibly-in-flight handles.
        try { candidate.fence = device.fence(); } catch (RuntimeException unavailable) { candidate.fence = null; }
    }

    /** Poll from render owner; disposal waits for both CPU leases and GPU completion. */
    public void pollRetired() {
        owner();
        java.util.Iterator<Generation> iterator = retired.iterator();
        while (iterator.hasNext()) {
            Generation generation = iterator.next();
            synchronized (this) { if (generation.references != 0) continue; }
            if (generation.fence == null) {
                try { generation.fence = device.fence(); } catch (RuntimeException unavailable) { continue; }
            }
            if (generation.fence == null || !generation.fence.signalled()) continue;
            destroy(generation); iterator.remove();
        }
    }
    private void destroy(Generation generation) {
        while (!generation.handles.isEmpty()) {
            int index = generation.handles.size() - 1;
            generation.handles.get(index).destroy(); generation.handles.remove(index);
        }
        generation.bindings.clear();
        generation.fence.destroy();
        generation.prepared.close();
    }
    /** Stop new leases and requests; keep polling until drained before destroying the device. */
    public synchronized void beginShutdown() {
        owner(); closing = true;
        if (current != null) {
            Generation old = current; current = null;
            retired.add(old);
            try { old.fence = device.fence(); } catch (RuntimeException unavailable) { old.fence = null; }
        }
    }
    public int retiredCount() { owner(); return retired.size(); }
    public long gpuBytes() { owner(); return gpuBytes; }
    public long peakGpuBytes() { owner(); return peakGpuBytes; }
    public int handleCount() { owner(); return handleCount; }
}
