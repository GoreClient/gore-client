package gg.gore.client.performance.resource;

import java.io.IOException;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** CPU-only prototype. The caller captures pack contents on their legal owner thread. */
public final class ResourcePreparation {
    private ResourcePreparation() {}

    public static final class Budget {
        private final long limit;
        private long used, peak;
        public Budget(long limit) {
            if (limit < 0) throw new IllegalArgumentException("negative limit");
            this.limit = limit;
        }
        synchronized Reservation reserve(long bytes) throws IOException {
            if (bytes < 0 || bytes > limit - used) throw new IOException("resource memory budget exceeded");
            used += bytes;
            peak = Math.max(peak, used);
            return new Reservation(this, bytes);
        }
        public synchronized long used() { return used; }
        public synchronized long peak() { return peak; }
    }

    static final class Reservation implements AutoCloseable {
        private final Budget budget;
        private long bytes;
        Reservation(Budget budget, long bytes) { this.budget = budget; this.bytes = bytes; }
        void shrink(long remaining) {
            synchronized (budget) {
                if (remaining < 0 || remaining > bytes) throw new IllegalArgumentException("invalid reservation shrink");
                budget.used -= bytes - remaining; bytes = remaining;
            }
        }
        @Override public void close() {
            synchronized (budget) { budget.used -= bytes; bytes = 0; }
        }
    }

    /** A pack input is read synchronously by capture; the supplied arrays must not be mutated during it. */
    public static final class Pack {
        final String identity;
        final Map<String, byte[]> resources;
        public Pack(String identity, Map<String, byte[]> resources) {
            this.identity = java.util.Objects.requireNonNull(identity);
            this.resources = java.util.Objects.requireNonNull(resources);
        }
    }

    /** Owner-thread source: return null only for absent paths; an actual read failure aborts capture. */
    public interface PackSource {
        String name();
        InputStream open(String path) throws IOException;
    }

    /** Immutable byte views; use only while the owning snapshot is open (or within the decoder call). */
    public static final class ResourceView {
        private final byte[] data, metadata;
        private final String sourceName, metadataSourceName;
        private final int sourceIndex, metadataSourceIndex;
        private ResourceView(byte[] data, Pack source, int sourceIndex, byte[] metadata, Pack metaSource, int metadataSourceIndex) {
            this.data = data; this.metadata = metadata;
            this.sourceName = source.identity; this.sourceIndex = sourceIndex;
            this.metadataSourceName = metaSource == null ? null : metaSource.identity;
            this.metadataSourceIndex = metadataSourceIndex;
        }
        public ByteBuffer data() { return ByteBuffer.wrap(data).asReadOnlyBuffer(); }
        public ByteBuffer metadata() { return metadata == null ? null : ByteBuffer.wrap(metadata).asReadOnlyBuffer(); }
        public String sourceName() { return sourceName; }
        public String metadataSourceName() { return metadataSourceName; }
        public int sourceIndex() { return sourceIndex; }
        public int metadataSourceIndex() { return metadataSourceIndex; }
    }

    /** Paths are exact canonical pack paths. As in vanilla, metadata uses the path plus '.mcmeta'. */
    private static ResourceView select(List<Pack> packs, String path) throws FileNotFoundException {
        String metadataPath = path + ".mcmeta";
        byte[] metadata = null;
        int metaIndex = -1;
        for (int i = packs.size() - 1; i >= 0; i--) {
            Pack pack = packs.get(i);
            if (metadata == null) {
                metadata = pack.resources.get(metadataPath);
                if (metadata != null) metaIndex = i;
            }
            byte[] bytes = pack.resources.get(path);
            if (bytes != null) return new ResourceView(bytes, pack, i, metadata, metaIndex < 0 ? null : packs.get(metaIndex), metaIndex);
        }
        throw new FileNotFoundException(path);
    }

    private static List<ResourceView> aggregate(List<Pack> packs, String path) throws FileNotFoundException {
        String metadataPath = path + ".mcmeta";
        List<ResourceView> results = new ArrayList<>();
        for (int i = 0; i < packs.size(); i++) {
            Pack pack = packs.get(i);
            byte[] bytes = pack.resources.get(path);
            if (bytes == null) continue;
            byte[] metadata = pack.resources.get(metadataPath);
            results.add(new ResourceView(bytes, pack, i, metadata, metadata == null ? null : pack, metadata == null ? -1 : i));
        }
        if (results.isEmpty()) throw new FileNotFoundException(path);
        return Collections.unmodifiableList(results);
    }

    /** Captured ordered pack view, preserving shadowed data needed by aggregate lookups. */
    public static final class Snapshot implements AutoCloseable {
        private final List<Pack> packs;
        private final Set<String> requested;
        private final String digest;
        private final Reservation reservation;
        private boolean closed;
        private Snapshot(List<Pack> packs, Set<String> requested, String digest, Reservation reservation) {
            this.packs = packs; this.requested = requested; this.digest = digest; this.reservation = reservation;
        }
        public String digest() { return digest; }
        private void ensureOpen() { if (closed) throw new IllegalStateException("closed snapshot"); }
        public synchronized ResourceView getResource(String path) throws FileNotFoundException {
            ensureOpen(); requireCaptured(requested, path); return select(packs, path);
        }
        public synchronized List<ResourceView> getResources(String path) throws FileNotFoundException {
            ensureOpen(); requireCaptured(requested, path); return aggregate(packs, path);
        }
        /** Independent caller-owned copy, not charged to the snapshot's budget. */
        public synchronized byte[] copy(String path) {
            ensureOpen(); requireCaptured(requested, path);
            try { return select(packs, path).data.clone(); }
            catch (FileNotFoundException missing) { return null; }
        }
        @Override public synchronized void close() {
            if (!closed) { closed = true; packs.clear(); reservation.close(); }
        }
    }

    public static Snapshot capture(List<Pack> lowToHigh, Budget budget, int maxEntries) throws IOException {
        if (maxEntries < 0) throw new IllegalArgumentException("negative entry cap");
        List<Pack> ordered = new ArrayList<>();
        int entries = 0;
        long size = 0;
        for (Pack pack : lowToHigh) {
            Map<String, byte[]> sorted = new TreeMap<>();
            for (Map.Entry<String, byte[]> entry : pack.resources.entrySet()) {
                if (entries == maxEntries) throw new IOException("resource entry limit exceeded");
                entries++;
                byte[] bytes = java.util.Objects.requireNonNull(entry.getValue());
                sorted.put(java.util.Objects.requireNonNull(entry.getKey()), bytes);
                size = Math.addExact(size, bytes.length);
            }
            ordered.add(new Pack(pack.identity, sorted));
        }
        Reservation reservation = budget.reserve(size);
        try {
            for (Pack pack : ordered) {
                for (Map.Entry<String, byte[]> entry : pack.resources.entrySet()) {
                    entry.setValue(entry.getValue().clone());
                }
            }
            return new Snapshot(ordered, null, digest(ordered, null), reservation);
        } catch (RuntimeException | Error failure) { reservation.close(); throw failure; }
    }

    /** Capture only explicitly requested paths and their metadata, before dispatching any workers.
     * Reserves the maximum payload plus temporary stream assembly allowance up front; shrinks to actual payload on success.
     * Input-stream internals and map/object overhead are outside logical payload accounting.
     */
    public static Snapshot captureRequested(List<? extends PackSource> lowToHigh, Set<String> paths,
                                            Budget budget, int maxEntries, int maxEntryBytes, long maxCaptureBytes) throws IOException {
        if (maxEntries < 0 || maxEntryBytes < 0 || maxCaptureBytes < 0) throw new IllegalArgumentException("negative capture limit");
        if (paths.size() > maxEntries) throw new IOException("requested path cap exceeded");
        Set<String> requested = Collections.unmodifiableSet(new TreeSet<>(paths));
        Set<String> rawPaths = new TreeSet<>(requested);
        for (String path : requested) rawPaths.add(path + ".mcmeta");
        int bufferSize = Math.max(1, Math.min(8192, maxEntryBytes));
        Reservation reservation = budget.reserve(Math.addExact(maxCaptureBytes, 3L * maxEntryBytes + bufferSize + 32));
        try {
            byte[] buffer = new byte[bufferSize];
            List<Pack> ordered = new ArrayList<>();
            long total = 0;
            int entries = 0;
            for (PackSource source : lowToHigh) {
                Map<String, byte[]> contents = new TreeMap<>();
                for (String path : rawPaths) {
                    try (InputStream stream = source.open(path)) {
                        if (stream == null) continue;
                        if (entries == maxEntries) throw new IOException("resource entry limit exceeded");
                        int limit = (int)Math.min(maxEntryBytes, maxCaptureBytes - total);
                        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(32, limit));
                        for (;;) {
                            int count = stream.read(buffer, 0, (int)Math.min(buffer.length, (long)limit - out.size() + 1));
                            if (count < 0) break;
                            if (count == 0) {
                                int single = stream.read();
                                if (single < 0) break;
                                buffer[0] = (byte)single; count = 1;
                            }
                            if (count > limit - out.size()) throw new IOException("resource stream exceeds capture cap: " + path);
                            out.write(buffer, 0, count);
                        }
                        byte[] bytes = out.toByteArray();
                        contents.put(path, bytes); total += bytes.length; entries++;
                    }
                }
                ordered.add(new Pack(source.name(), contents));
            }
            String digest = digest(ordered, requested);
            reservation.shrink(total);
            return new Snapshot(ordered, requested, digest, reservation);
        } catch (IOException | RuntimeException | Error failure) { reservation.close(); throw failure; }
    }

    private static void requireCaptured(Set<String> requested, String path) {
        if (requested != null && !requested.contains(path)) throw new IllegalArgumentException("uncaptured resource dependency: " + path);
    }

    private static String digest(List<Pack> ordered, Set<String> requested) {
        MessageDigest digest = hash();
        field(digest, "gore-ordered-resource-v2");
        field(digest, requested == null ? "full" : "requested");
        if (requested != null) {
            field(digest, Integer.toString(requested.size()));
            for (String path : requested) field(digest, path);
        }
        field(digest, Integer.toString(ordered.size()));
        for (Pack pack : ordered) {
            field(digest, pack.identity); field(digest, Integer.toString(pack.resources.size()));
            for (Map.Entry<String, byte[]> entry : pack.resources.entrySet()) {
                field(digest, entry.getKey()); field(digest, entry.getValue());
            }
        }
        return hex(digest.digest());
    }

    public static final class Cancellation {
        private final AtomicBoolean cancelled = new AtomicBoolean();
        public void cancel() { cancelled.set(true); }
        public void check() throws IOException {
            if (cancelled.get() || Thread.currentThread().isInterrupted()) throw new IOException("resource preparation cancelled");
        }
    }

    public interface Decoder {
        /** Must not mutate or retain input. Bound output and temporary allocations before allocating. */
        byte[] decode(byte[] source, int maxOutputBytes, Cancellation cancellation) throws IOException;
    }

    /** Worker-local access to the captured pack view. No live resource-manager calls or retained views. */
    public static final class ResourceInput {
        private final List<Pack> packs;
        private final Set<String> requested;
        private final ResourceView selected;
        private ResourceInput(List<Pack> packs, Set<String> requested, ResourceView selected) { this.packs = packs; this.requested = requested; this.selected = selected; }
        public ResourceView selected() { return selected; }
        public ResourceView getResource(String path) throws FileNotFoundException { requireCaptured(requested, path); return select(packs, path); }
        public List<ResourceView> getResources(String path) throws FileNotFoundException { requireCaptured(requested, path); return aggregate(packs, path); }
    }

    public interface ResourceDecoder {
        /** All dependencies must be captured; bound output/scratch and do not retain any input views. */
        byte[] decode(ResourceInput input, int maxOutputBytes, Cancellation cancellation) throws IOException;
    }

    public static final class Job {
        final String path, format;
        final int outputLimit, temporaryLimit;
        final Decoder decoder;
        final ResourceDecoder resourceDecoder;
        public Job(String path, String format, int outputLimit, int temporaryLimit, Decoder decoder) {
            this(path, format, outputLimit, temporaryLimit, java.util.Objects.requireNonNull(decoder), null);
        }
        public static Job withResources(String path, String format, int outputLimit, int temporaryLimit, ResourceDecoder decoder) {
            return new Job(path, format, outputLimit, temporaryLimit, null, java.util.Objects.requireNonNull(decoder));
        }
        private Job(String path, String format, int outputLimit, int temporaryLimit, Decoder decoder, ResourceDecoder resourceDecoder) {
            if (outputLimit < 0 || temporaryLimit < 0) throw new IllegalArgumentException("negative job limit");
            this.path = java.util.Objects.requireNonNull(path);
            this.format = java.util.Objects.requireNonNull(format);
            this.outputLimit = outputLimit;
            this.temporaryLimit = temporaryLimit;
            this.decoder = decoder;
            this.resourceDecoder = resourceDecoder;
        }
    }

    public static final class Prepared implements AutoCloseable {
        private final Map<String, byte[]> artifacts;
        private final Reservation reservation;
        private final String digest;
        private boolean closed;
        private Prepared(Map<String, byte[]> artifacts, Reservation reservation, String digest) {
            this.artifacts = artifacts; this.reservation = reservation; this.digest = digest;
        }
        public String digest() { return digest; }
        public synchronized java.nio.ByteBuffer artifact(String path) {
            if (closed) throw new IllegalStateException("closed preparation");
            byte[] value = artifacts.get(path);
            return value == null ? null : java.nio.ByteBuffer.wrap(value).asReadOnlyBuffer();
        }
        @Override public synchronized void close() {
            if (!closed) { closed = true; artifacts.clear(); reservation.close(); }
        }
    }

    /** A single coordinator at a time, with at most workers jobs submitted, no unbounded task queue. */
    public static final class Preparer {
        private final int workers;
        private final Budget budget;
        private final AtomicBoolean busy = new AtomicBoolean();
        public Preparer(int workers, Budget budget) {
            if (workers < 1 || workers > 8) throw new IllegalArgumentException("workers must be 1..8");
            this.workers = workers; this.budget = budget;
        }

        public Prepared prepare(Snapshot snapshot, List<Job> jobs, Cancellation cancellation, ArtifactCache cache) throws IOException {
            if (!busy.compareAndSet(false, true)) throw new IOException("previous resource preparation still draining");
            try {
                // Prevent closing the captured bytes until all workers have drained. The workers only read them.
                synchronized (snapshot) {
                    if (snapshot.closed) throw new IOException("closed resource snapshot");
                    if (snapshot.reservation.budget != budget) throw new IOException("snapshot belongs to a different resource budget");
                    return run(snapshot, new ArrayList<>(jobs), cancellation, cache);
                }
            } finally { busy.set(false); }
        }

        private Prepared run(Snapshot snapshot, List<Job> jobs, Cancellation cancellation, ArtifactCache cache) throws IOException {
            cancellation.check();
            long retained = 0, maxTemporary = 0;
            java.util.Set<String> names = new java.util.HashSet<>();
            for (Job job : jobs) {
                if (!names.add(job.path)) throw new IOException("duplicate resource job: " + job.path);
                requireCaptured(snapshot.requested, job.path);
                select(snapshot.packs, job.path);
                retained = Math.addExact(retained, job.outputLimit);
                maxTemporary = Math.max(maxTemporary, job.temporaryLimit);
            }
            Reservation output = budget.reserve(retained);
            Reservation scratch;
            try { scratch = budget.reserve(Math.multiplyExact(maxTemporary, Math.min(workers, jobs.size()))); }
            catch (IOException | RuntimeException failure) { output.close(); throw failure; }
            ExecutorService pool;
            try { pool = Executors.newFixedThreadPool(workers); }
            catch (RuntimeException | Error failure) { scratch.close(); output.close(); throw failure; }
            CompletionService<Map.Entry<String, byte[]>> completion = new ExecutorCompletionService<>(pool);
            Map<String, byte[]> results = new LinkedHashMap<>();
            int submitted = 0, received = 0;
            Throwable failure = null;
            boolean interrupted = false;
            boolean success = false;
            try {
                while (received < jobs.size()) {
                    while (failure == null && submitted < jobs.size() && submitted - received < workers) {
                        try {
                            cancellation.check();
                            final Job job = jobs.get(submitted);
                            completion.submit(() -> {
                                cancellation.check();
                                String key = artifactKey(snapshot.digest, job.path, job.format, job.outputLimit, job.resourceDecoder != null);
                                byte[] bytes = cache == null ? null : cache.get(key, job.outputLimit);
                                if (bytes == null) {
                                    ResourceView selected = select(snapshot.packs, job.path);
                                    bytes = job.resourceDecoder == null
                                        ? job.decoder.decode(selected.data, job.outputLimit, cancellation)
                                        : job.resourceDecoder.decode(new ResourceInput(snapshot.packs, snapshot.requested, selected), job.outputLimit, cancellation);
                                    if (bytes == null || bytes.length > job.outputLimit) throw new IOException("invalid decoder result");
                                    cancellation.check();
                                    if (cache != null) cache.put(key, bytes);
                                }
                                cancellation.check();
                                return new java.util.AbstractMap.SimpleImmutableEntry<>(job.path, bytes);
                            });
                            submitted++;
                        } catch (IOException | RuntimeException problem) { failure = problem; cancellation.cancel(); }
                    }
                    if (received == submitted) break;
                    try {
                        Map.Entry<String, byte[]> entry = completion.take().get();
                        received++;
                        if (failure == null) results.put(entry.getKey(), entry.getValue());
                    } catch (InterruptedException problem) {
                        interrupted = true; failure = problem; cancellation.cancel();
                    } catch (ExecutionException problem) {
                        received++; if (failure == null) failure = problem.getCause(); cancellation.cancel();
                    }
                }
                if (failure != null) throw new IOException("resource preparation failed", failure);
                cancellation.check();
                long actual = 0;
                for (byte[] bytes : results.values()) actual += bytes.length;
                output.shrink(actual);
                Prepared prepared = new Prepared(results, output, snapshot.digest);
                success = true;
                return prepared;
            } catch (IOException | RuntimeException | Error problem) {
                cancellation.cancel(); throw problem;
            } finally {
                pool.shutdown();
                // Do not release reservations or the snapshot while a submitted decoder is still running.
                while (!pool.isTerminated()) {
                    try { pool.awaitTermination(1, java.util.concurrent.TimeUnit.SECONDS); }
                    catch (InterruptedException problem) { interrupted = true; }
                }
                if (!success) { results.clear(); output.close(); }
                scratch.close();
                if (interrupted) Thread.currentThread().interrupt();
            }
        }
    }

    static String artifactKey(String snapshot, String path, String format, int outputLimit, boolean contextual) {
        MessageDigest digest = hash();
        field(digest, "gore-processed-resource-v2"); field(digest, snapshot); field(digest, path); field(digest, format);
        field(digest, Integer.toString(outputLimit)); field(digest, contextual ? "context" : "raw");
        return hex(digest.digest());
    }
    static MessageDigest hash() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    static void field(MessageDigest digest, String value) { field(digest, value.getBytes(StandardCharsets.UTF_8)); }
    static void field(MessageDigest digest, byte[] value) {
        int n = value.length;
        digest.update((byte)(n >>> 24)); digest.update((byte)(n >>> 16)); digest.update((byte)(n >>> 8)); digest.update((byte)n);
        digest.update(value);
    }
    static String hex(byte[] bytes) {
        char[] chars = new char[bytes.length * 2];
        String digits = "0123456789abcdef";
        for (int i = 0; i < bytes.length; i++) { chars[i * 2] = digits.charAt((bytes[i] & 255) >>> 4); chars[i * 2 + 1] = digits.charAt(bytes[i] & 15); }
        return new String(chars);
    }
}
