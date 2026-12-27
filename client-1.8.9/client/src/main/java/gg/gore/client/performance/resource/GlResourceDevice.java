package gg.gore.client.performance.resource;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Explicit render-owner adapter for independent generation-owned GL objects, not vanilla texture IDs. */
public final class GlResourceDevice implements ResourceGenerations.Device {
    public interface Backend {
        /** Verify the expected context is current. Calls must use the same context throughout its lifetime. */
        void requireContext();
        /** Create only; if throwing after allocation, clean up the unregistered object. */
        int createTexture();
        int createBuffer();
        /** Synchronous client-memory transfer; never retain the scratch view. Restore touched GL state. */
        void uploadTexture(int id, int width, int height, boolean blur, boolean clamp, ByteBuffer nativeArgb) throws IOException;
        void uploadBuffer(int id, ByteBuffer bytes) throws IOException;
        void deleteTexture(int id);
        void deleteBuffer(int id);
        ResourceGenerations.Fence fence();
    }

    public enum Kind { TEXTURE, BUFFER }
    public static final class Binding {
        final String name, artifact;
        final Kind kind;
        public Binding(String name, String artifact, Kind kind) {
            this.name = Objects.requireNonNull(name); this.artifact = Objects.requireNonNull(artifact); this.kind = Objects.requireNonNull(kind);
        }
    }
    public final class Handle implements ResourceGenerations.Handle {
        private final Kind kind;
        private int id;
        private Handle(Kind kind, int id) {
            if (id <= 0) throw new IllegalStateException("GL object allocation failed");
            this.kind = kind; this.id = id;
        }
        public Kind kind() { return kind; }
        /** Do not retain or submit the ID beyond the current generation render boundary. */
        public int id() { owner(); if (id == 0) throw new IllegalStateException("destroyed GL handle"); return id; }
        @Override public void destroy() {
            owner();
            if (id == 0) return;
            if (kind == Kind.TEXTURE) backend.deleteTexture(id); else backend.deleteBuffer(id);
            id = 0;
        }
    }

    private final Thread owner = Thread.currentThread();
    private final Backend backend;
    private final List<Binding> bindings;
    private final ByteBuffer scratch;
    private final int maxTextureDimension;

    /** scratch is exclusive caller-owned direct storage, allocated/freed once outside all generations.
     * The caller must drain generations before releasing it, and must not bind retired IDs later.
     */
    public GlResourceDevice(Backend backend, List<Binding> bindings, ByteBuffer scratch, int maxTextureDimension) {
        this.backend = Objects.requireNonNull(backend);
        if (!scratch.isDirect() || scratch.isReadOnly() || scratch.capacity() == 0 || maxTextureDimension < 1) throw new IllegalArgumentException("invalid GL staging limits");
        this.scratch = scratch.duplicate().order(ByteOrder.nativeOrder());
        this.maxTextureDimension = maxTextureDimension;
        List<Binding> copy = new ArrayList<>(bindings);
        Set<String> names = new HashSet<>();
        for (Binding binding : copy) if (!names.add(binding.name)) throw new IllegalArgumentException("duplicate GL binding " + binding.name);
        this.bindings = Collections.unmodifiableList(copy);
        owner();
    }

    private void owner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("GL resource owner required");
        backend.requireContext();
    }

    private static final class Upload {
        final Binding binding;
        final ByteBuffer bytes;
        final int width, height, flags;
        Upload(Binding binding, ByteBuffer bytes, int width, int height, int flags) {
            this.binding = binding; this.bytes = bytes; this.width = width; this.height = height; this.flags = flags;
        }
    }

    @Override public void upload(ResourcePreparation.Prepared prepared, ResourceGenerations.Registrar registrar) throws IOException {
        owner();
        // Validate all CPU artifacts before creating even one GL handle.
        List<Upload> uploads = new ArrayList<>(bindings.size());
        for (Binding binding : bindings) {
            ByteBuffer bytes = prepared.artifact(binding.artifact);
            if (bytes == null) throw new IOException("missing GL artifact " + binding.artifact);
            bytes.order(ByteOrder.BIG_ENDIAN);
            int width = 0, height = 0, flags = 0;
            if (binding.kind == Kind.TEXTURE) {
                if (bytes.remaining() < 12) throw new IOException("truncated texture artifact");
                flags = bytes.getInt(); width = bytes.getInt(); height = bytes.getInt();
                if ((flags & ~3) != 0 || width < 1 || height < 1 || width > maxTextureDimension || height > maxTextureDimension
                    || (long)width * height * 4 != bytes.remaining()) throw new IOException("invalid texture artifact dimensions/flags");
            }
            if (bytes.remaining() == 0 || bytes.remaining() > scratch.capacity()) throw new IOException("GL staging cap exceeded");
            uploads.add(new Upload(binding, bytes, width, height, flags));
        }
        for (Upload upload : uploads) {
            Binding binding = upload.binding;
            Handle handle = registrar.create(binding.name, upload.bytes.remaining(), () -> new Handle(binding.kind,
                binding.kind == Kind.TEXTURE ? backend.createTexture() : backend.createBuffer()));
            // Register before upload so failures after allocation are fenced by the generation owner.
            scratch.clear();
            if (binding.kind == Kind.TEXTURE) {
                while (upload.bytes.hasRemaining()) scratch.putInt(upload.bytes.getInt());
                scratch.flip();
                backend.uploadTexture(handle.id(), upload.width, upload.height, (upload.flags & 1) != 0, (upload.flags & 2) != 0, scratch);
            } else {
                scratch.put(upload.bytes); scratch.flip();
                backend.uploadBuffer(handle.id(), scratch);
            }
        }
    }

    @Override public ResourceGenerations.Fence fence() { owner(); return Objects.requireNonNull(backend.fence(), "GL retirement fence"); }
}
