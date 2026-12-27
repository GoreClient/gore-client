package gg.gore.client.performance.cloud;

import gg.gore.client.performance.GraphicsStartup;
import java.io.*;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import net.fabricmc.loader.api.*;
import net.fabricmc.loader.api.metadata.ModOrigin;

/** Checks that the 1.8.9 cloud code is the one this was written for. Presets do not turn it on. */
final class CloudReplayGate {
    private static final String MC = "net/minecraft/unmapped/";
    static final String WORLD = MC+"C_24384787", BUILDER = MC+"C_93396801",
            TESS = MC+"C_96603444", UPLOADER = MC+"C_17281583";
    static final String FORMAT = MC+"C_26773790";
    private static final String[][] PINS = {
        {WORLD, "a9f38870b50c92c049fcd7b41995ab9bc152e831a5d25e17d090b33354e24b07"},
        {BUILDER, "3b3a7983bcc0be0d553f09b616316215b3f2d6ec698fb377307a3cf073a0092b"},
        {TESS, "3e1535f44354d963697fc5948816ed9b04281f99c1b7e17f822083083972e7bc"},
        {UPLOADER, "2363d8aa6f6ebe145e8fa7b794208b2403c951c6456cd9cff003ae2a694dc6e3"},
        {UPLOADER+"$14447104", "740583b19bdee3b6765954b8a7c63b90fd0a0379fcb7a74d2a0c0c15565e5a41"},
        {BUILDER+"$84289903", "75b5df54bd2e15484e5ccc94bac7f38b15202eff09c9cfe9584a5cc7f7d97643"},
        {FORMAT, "3ee7d21e071e21c8c0440990afe159b2fed56794875d6d057b742edae0d8a14e"},
        {MC+"C_90362304", "0456533d7d0058cf2b3aedac1485b192d7b01578b981885cb64b9c083f7ebb07"},
        {MC+"C_28271920", "662ab2e5f00b061fff0d0a317ecbcdca6e1cd50adf45eafad03a9c6563b18b4f"}
    };
    private static final boolean REQUESTED = GraphicsStartup.requested(GraphicsStartup.FANCY_CLOUD_REPLAY)
            && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static boolean checked, permitted;
    private static volatile int ready;
    private static final Map<String,byte[]> owners = new HashMap<>();
    private CloudReplayGate() {}
    static boolean requested() {
        return REQUESTED;
    }
    static synchronized boolean enable() {
        if (!requested()) return false;
        if (!checked) {
            checked = true;
            try { permitted = verify(FabricLoader.getInstance()); }
            catch (Exception | LinkageError mismatch) { permitted = false; }
            if (!permitted) {
                owners.clear();
                System.err.println("[Gore Fancy] Archive mismatch: preserving stock clouds.");
            }
        }
        return permitted;
    }
    static synchronized byte[] take(String name) { return owners.remove(name); }
    static synchronized void accept(String name) {
        if (ready < 0) return;
        ready |= WORLD.equals(name) ? 1 : BUILDER.equals(name) ? 2 :
                TESS.equals(name) ? 4 : UPLOADER.equals(name) ? 8 : 0;
    }
    static synchronized void reject(String name) {
        ready = -1;
        System.err.println("[Gore Fancy] Preserving original emission: " + name);
    }
    static boolean active() { return ready == 15 && requested(); }

    private static String pin(String id) {
        switch (id) {
            case "fabricloader": return "93044e4dd46de5d8136701292f05e868da096d2c9fddb4793e4fdbcc63efc695";
            case "celeritas": return "0bdaa58799a527e6fd7d6bb7c8f9c636fab025e09d2e53817a1cb8cf2fdd93ad";
            case "packs": return "3c2ebe7cb1ee1469d2d31dc6f483e17518bab7fe5d3d3c2be7fd82578edf8fee";
            case "pylon": return "7bd7040f1e190c5c4abade7b7866330b29ee5ab8f3e3e98b6b5f8009e413ee41";
            case "sarcio": return "c03c4d3212b82a7251db3509e0b38df185feedc9254536ef6ab403bfb556c5f4";
            case "osl": return "02d55f63cd767be27c35682de3271b25aeb0af701b8b3b23d0f03a0ac9ed619f";
            case "asynclogger": return "227847e9446f16fa1757070b8059f43c9a4e7106eeedad6d6d105e838dbb46b6";
            case "dynamic_fps": return "525822f3965dd687b859631efe3a5ec0cefa128fc40e649aa0ff42bfddc49241";
            case "windows-priority-boost": return "e645d4a68346bab435daeb4b8c5a8acc64539ed50647a40184fdeb73b715e7e2";
            default: return null;
        }
    }
    private static String hash(InputStream in, ByteArrayOutputStream copy) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) != -1;) {
            digest.update(buf, 0, n);
            if (copy != null) {
                if (copy.size()+n > 1048576) throw new IOException("unexpected owner size");
                copy.write(buf,0,n);
            }
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte b : digest.digest()) hex.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
        return hex.toString();
    }
    private static boolean verify(FabricLoader loader) throws Exception {
        if (loader.isDevelopmentEnvironment() || !loader.getClass().getName().equals("net.fabricmc.loader.impl.FabricLoaderImpl")) return false;
        Map<String,ModContainer> all = new HashMap<>();
        for (ModContainer mod : loader.getAllMods())
            if (all.put(mod.getMetadata().getId(),mod) != null) return false;
        if (!all.keySet().containsAll(Arrays.asList("minecraft","java","gore_client","fabricloader","mixinextras"))) return false;
        if (all.containsKey("celeritas") && !all.containsKey("pylon")) return false;
        for (ModContainer mod : all.values()) {
            String id = mod.getMetadata().getId(), version = mod.getMetadata().getVersion().getFriendlyString();
            if (mod.getContainingMod().isPresent()) {
                int depth = 0;
                ModContainer root = mod;
                while (root.getContainingMod().isPresent()) {
                    ModOrigin origin = root.getOrigin();
                    root = root.getContainingMod().get();
                    String parent = root.getMetadata().getId();
                    if (++depth > 8 || origin.getKind()!=ModOrigin.Kind.NESTED || !parent.equals(origin.getParentModId()) || all.get(parent)!=root)
                        return false;
                }
                String rootId = root.getMetadata().getId();
                if (pin(rootId)==null) return false;
                if ("fabricloader".equals(rootId) && (depth!=1 || !"mixinextras".equals(id) || !"0.5.5".equals(version))) return false;
                continue;
            }
            if (id.equals("java")) {
                if (!version.equals("8") && !version.equals("25")) return false;
                continue;
            }
            ModOrigin o = mod.getOrigin();
            if (o.getKind()!=ModOrigin.Kind.PATH || o.getPaths().size()!=1) return false;
            Path file = o.getPaths().get(0);
            if (!Files.isRegularFile(file)) return false;
            if ("minecraft".equals(id)) {
                if (!"1.8.9".equals(version)) return false;
                try (ZipFile zip = new ZipFile(file.toFile())) {
                    for (String[] row : PINS) {
                        ZipEntry entry = zip.getEntry(row[0]+".class");
                        if (entry==null) return false;
                        ByteArrayOutputStream copy = new ByteArrayOutputStream();
                        try (InputStream in = zip.getInputStream(entry)) {
                            if (!row[1].equals(hash(in,copy))) return false;
                        }
                        if (row[0].equals(WORLD)||row[0].equals(BUILDER)||row[0].equals(TESS)||row[0].equals(UPLOADER))
                            owners.put(row[0],copy.toByteArray());
                    }
                }
            } else if ("gore_client".equals(id)) {
                if (!"0.1.8".equals(version)) return false;
            } else {
                String pin = pin(id);
                if (pin==null) return false;
                try (InputStream in = Files.newInputStream(file)) {
                    String actual = hash(in,null);
                    if (!pin.equals(actual)) return false;
                }
            }
        }
        return owners.size()==4 && all.get("mixinextras").getContainingMod().orElse(null)==all.get("fabricloader");
    }
}
