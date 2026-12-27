package gg.gore.client.performance.resource.minecraft;

import gg.gore.client.performance.resource.ResourcePreparation;
import net.minecraft.client.resource.pack.ResourcePack;
import net.minecraft.resource.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Explicit owner-thread capture of a stable vanilla pack list; never invokes reload listeners. */
public final class VanillaPackCapture {
    private VanillaPackCapture() {}

    public static String path(Identifier id) {
        String namespace = id.getNamespace(), path = id.getPath();
        if (!namespace.matches("[a-z0-9_.-]+") || namespace.equals(".") || namespace.equals("..") || path.isEmpty()
            || path.indexOf('\\') >= 0 || path.indexOf(':') >= 0) throw new IllegalArgumentException("unsupported pack identifier: " + id);
        for (String part : path.split("/", -1)) if (part.isEmpty() || part.equals(".") || part.equals("..")) throw new IllegalArgumentException("unsupported pack path: " + id);
        return "assets/" + namespace + "/" + path;
    }

    /** Caller must own the pack handles and keep their contents stable for this synchronous capture.
     * The identifier collection is the complete declared dependency scope, including optional/missing resources.
     */
    public static ResourcePreparation.Snapshot capture(List<? extends ResourcePack> lowToHigh,
                                                        Collection<Identifier> identifiers,
                                                        ResourcePreparation.Budget budget, int maxEntries,
                                                        int maxEntryBytes, long maxCaptureBytes) throws IOException {
        Set<String> paths = new TreeSet<>();
        for (Identifier id : identifiers) paths.add(path(id));
        List<ResourcePreparation.PackSource> sources = new ArrayList<>();
        for (ResourcePack pack : lowToHigh) {
            final String name = pack.getName();
            final Set<String> namespaces = new HashSet<>(pack.getNamespaces());
            sources.add(new ResourcePreparation.PackSource() {
                @Override public String name() { return name; }
                @Override public InputStream open(String path) throws IOException {
                    int separator = path.indexOf('/', "assets/".length());
                    String namespace = path.substring("assets/".length(), separator);
                    if (!namespaces.contains(namespace)) return null;
                    Identifier id = new Identifier(namespace, path.substring(separator + 1));
                    return pack.hasResource(id) ? pack.getResource(id) : null;
                }
            });
        }
        return ResourcePreparation.captureRequested(sources, paths, budget, maxEntries, maxEntryBytes, maxCaptureBytes);
    }
}
