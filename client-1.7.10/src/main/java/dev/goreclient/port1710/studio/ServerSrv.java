package dev.goreclient.port1710.studio;

import com.mojang.patchy.BlockedServers;
import java.util.Hashtable;
import java.util.ServiceLoader;
import java.util.function.Supplier;
import javax.naming.NameNotFoundException;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.DirContext;
import javax.naming.spi.InitialContextFactory;

/**
 * The game's lookup of "_minecraft._tcp" records, for every server.
 *
 * The vanilla lookup cannot work on Java 9 and later: Mojang's Netty patch (com.mojang.patchy.BlockingICFB,
 * installed the first time anything connects) creates the JDK's DNS class by reflection, and Java modules
 * refuse that. Vanilla hides the error and joins the plain name, which for minemen.club is only a website.
 * Asking the JDK for its DNS provider as a service is the supported way and does not pass through that patch.
 */
public final class ServerSrv {
    private static final String PROVIDER = "com.sun.jndi.dns.DnsContextFactory";
    private static final ThreadLocal<Boolean> SKIP = new ThreadLocal<>();
    /** This computer's own DNS servers. Only tests change it. */
    static String servers = "dns:";

    private ServerSrv() {}

    /** Runs a vanilla address parse without DNS, for the render thread. */
    public static <T> T withoutLookup(Supplier<T> parse) {
        SKIP.set(Boolean.TRUE);
        try {
            return parse.get();
        } finally {
            SKIP.remove();
        }
    }

    /** Never null: the plain name stands in for a failed lookup, as in vanilla. */
    public static String[] parse(String host) {
        String[] found = SKIP.get() == null ? find(host) : null;
        return found == null ? plain(host) : found;
    }

    /** Host and port to join: the record's, or the name itself when it has none. Null when DNS gave no answer. */
    public static String[] find(String host) {
        // An IP address or a local name has no record. Do not make it wait for DNS.
        if (host.indexOf('.') < 0 || host.indexOf(':') >= 0 || host.matches("[0-9.]+")) return plain(host);
        String name = "_minecraft._tcp." + host;
        // Mojang's patch also hides the records of servers it blocks. Keep that.
        if (BlockedServers.isBlockedServer(name)) return plain(host);
        try {
            String[] target = target(query(name));
            return target == null ? plain(host) : target;
        } catch (NameNotFoundException none) {
            return plain(host);
        } catch (NamingException | RuntimeException | LinkageError failed) {
            System.out.println("[Gore] SRV lookup failed for " + host + ": " + failed);
            return null;
        }
    }

    private static String[] plain(String host) {
        return new String[] {host, "25565"};
    }

    static String query(String name) throws NamingException {
        Hashtable<String, String> env = new Hashtable<>();
        env.put("java.naming.factory.initial", PROVIDER);
        env.put("java.naming.provider.url", servers);
        // Per DNS server: 0.7 s, then 1.4 s. A lost packet gets a second chance.
        env.put("com.sun.jndi.dns.timeout.initial", "700");
        env.put("com.sun.jndi.dns.timeout.retries", "2");
        for (InitialContextFactory factory : ServiceLoader.loadInstalled(InitialContextFactory.class)) {
            if (!factory.getClass().getName().equals(PROVIDER)) continue;
            DirContext dns = (DirContext) factory.getInitialContext(env);
            try {
                Attribute records = dns.getAttributes(name, new String[] {"SRV"}).get("SRV");
                return records == null || records.size() == 0 ? null : records.get().toString(); // First answer, as vanilla.
            } finally {
                dns.close();
            }
        }
        throw new NamingException("This Java has no DNS provider");
    }

    /** "priority weight port host." to host and port. Null when the record names no usable server. */
    static String[] target(String record) {
        if (record == null) return null;
        String[] parts = record.trim().split("\\s+");
        if (parts.length != 4 || !parts[2].matches("[0-9]{1,5}")) return null;
        int port = Integer.parseInt(parts[2]);
        String host = parts[3].endsWith(".") ? parts[3].substring(0, parts[3].length() - 1) : parts[3];
        return host.isEmpty() || port < 1 || port > 65535 ? null : new String[] {host, parts[2]};
    }
}
