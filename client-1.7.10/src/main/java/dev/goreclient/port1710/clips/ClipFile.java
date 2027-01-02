package dev.goreclient.port1710.clips;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** A saved clip. The first part can be read on its own, so a list of many clips opens fast. */
public final class ClipFile {
    public static final String END = ".goreclip";

    /** The name you gave it, or null. */
    public String name() {
        String n = path.getFileName().toString().replace(END, "");
        return n.matches("\\d{4}-\\d\\d-\\d\\d_\\d\\d\\.\\d\\d\\.\\d\\d(_\\d+)?") ? null : n;
    }
    /** What is left of a name that Windows takes as a file name. Empty if nothing is. */
    public static String clean(String name) {
        String n = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll(" +", " ").trim();
        while (n.endsWith(".") || n.endsWith(" ")) n = n.substring(0, n.length() - 1);
        return n.matches("(?i)(con|prn|aux|nul|com\\d|lpt\\d)(\\..*)?") ? "_" + n : n;
    }
    /** That name in that folder, with a number if it is taken. */
    public static Path free(Path folder, String name, String end) {
        Path path = folder.resolve(name + end);
        for (int n = 2; Files.exists(path); n++) path = folder.resolve(name + " " + n + end);
        return path;
    }
    private static final int MAGIC = 0x474f5243, VERSION = 1;
    private static final int MOST = 4_000_000, LARGEST = 16 << 20;

    public final Path path;
    public final boolean modern;
    public final long made;
    public final int ticks;
    public final String place;
    /** A small jpg of the last moment, or nothing. */
    public final byte[] picture;

    public ClipFile(Path path, boolean modern, long made, int ticks, String place, byte[] picture) {
        this.path = path; this.modern = modern; this.made = made; this.ticks = ticks; this.place = place; this.picture = picture;
    }

    void write(List<Rec> records) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        Path part = path.resolveSibling(path.getFileName() + ".part");
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(part), 1 << 16))) {
            out.writeInt(MAGIC);
            out.writeByte(VERSION);
            out.writeBoolean(modern);
            out.writeLong(made);
            out.writeInt(ticks);
            out.writeUTF(place);
            out.writeInt(picture.length);
            out.write(picture);
            DataOutputStream body = new DataOutputStream(new BufferedOutputStream(new DeflaterOutputStream(out, deflater, 1 << 16), 1 << 16));
            body.writeInt(records.size());
            for (Rec rec : records) {
                byte[] data = rec.data();
                body.writeByte(rec.type);
                body.writeInt(rec.tick);
                body.writeByte(rec.part);
                body.writeInt(data.length);
                body.write(data);
            }
            body.close();
        } catch (IOException | RuntimeException failure) {
            Files.deleteIfExists(part);
            throw failure;
        } finally { deflater.end(); }
        Files.move(part, path, StandardCopyOption.REPLACE_EXISTING);
    }

    public static ClipFile head(Path path) throws IOException {
        try (DataInputStream in = open(path)) { return head(path, in); }
    }
    private static DataInputStream open(Path path) throws IOException {
        return new DataInputStream(new BufferedInputStream(Files.newInputStream(path), 1 << 16));
    }
    private static ClipFile head(Path path, DataInputStream in) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("This is not a Gore clip");
        if (in.readUnsignedByte() != VERSION) throw new IOException("This clip needs a newer Gore Client");
        boolean modern = in.readBoolean();
        long made = in.readLong();
        int ticks = in.readInt();
        String place = in.readUTF();
        int size = in.readInt();
        if (ticks < 1 || size < 0 || size > 1 << 20) throw new IOException("This clip is damaged");
        byte[] picture = new byte[size];
        in.readFully(picture);
        return new ClipFile(path, modern, made, ticks, place, picture);
    }

    /** Everything up to where a damaged file ends. */
    static ClipFile salvage(Path path, List<Rec> out) throws IOException {
        try (DataInputStream in = open(path)) {
            ClipFile head = head(path, in);
            DataInputStream body = new DataInputStream(new BufferedInputStream(new InflaterInputStream(in), 1 << 16));
            try {
                body.readInt();
                long held = 0;
                while (out.size() < MOST) {
                    byte type = body.readByte();
                    int tick = body.readInt(), within = body.readUnsignedByte(), size = body.readInt();
                    if (size < 0 || size > LARGEST || tick < 0 || type < 0) break;
                    byte[] data = new byte[size];
                    body.readFully(data);
                    Rec rec = new Rec(type, tick, within, data);
                    if (held > 64L << 20) rec.squeeze();
                    held += rec.held();
                    out.add(rec);
                }
            } catch (IOException end) { /* this is how far it goes */ }
            return head;
        }
    }

    static List<Rec> records(Path path) throws IOException {
        try (DataInputStream in = open(path)) {
            head(path, in);
            DataInputStream body = new DataInputStream(new BufferedInputStream(new InflaterInputStream(in), 1 << 16));
            int count = body.readInt();
            if (count < 1 || count > MOST) throw new IOException("This clip is damaged");
            List<Rec> out = new ArrayList<>(Math.min(count, 1 << 16));
            long held = 0;
            for (int i = 0; i < count; i++) {
                byte type = body.readByte();
                int tick = body.readInt(), within = body.readUnsignedByte(), size = body.readInt();
                if (size < 0 || size > LARGEST) throw new IOException("This clip is damaged");
                byte[] data = new byte[size];
                body.readFully(data);
                Rec rec = new Rec(type, tick, within, data);
                if (held > 64L << 20) rec.squeeze();   // a long one
                held += rec.held();
                out.add(rec);
            }
            return out;
        }
    }
}
