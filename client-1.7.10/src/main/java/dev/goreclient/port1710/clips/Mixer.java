package dev.goreclient.port1710.clips;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sound.Sound;
import net.minecraft.client.sound.SoundCategory;
import net.minecraft.client.sound.SoundPool;
import net.minecraft.client.sound.system.SoundManager;
import net.minecraft.client.resource.Identifier;
import paulscode.sound.SoundBuffer;
import paulscode.sound.codecs.CodecJOrbis;

/** The sound of a video, worked out the way the game would play it: by distance and side, with the volume of each kind of sound as you set it. */
final class Mixer implements Replay.Ears {
    private static final class Tone { short[] left, right; float rate; }
    private static final class Note {
        Tone tone; double at, step; float gain, reach, x, y, z; boolean near; int group;
    }
    private final Minecraft game;
    private final int fps;
    private final Source source;
    private final Project.Part part;
    private final Map<Identifier, Tone> tones = new HashMap<>();
    private final List<Note> voices = new ArrayList<>();

    Mixer(Minecraft game, int fps, Source source, Project.Part part) { this.game = game; this.fps = fps; this.source = source; this.part = part; }

    /** Songs that began before this moment are in the middle of playing. */
    void catchUp(double when) {
        for (int i = source.first[(int) Math.max(0, when - 20 * 360)], end = source.first[(int) Math.min(source.file.ticks, when)]; i < end; i++) {
            Rec rec = source.records.get(i);
            if (rec.type != Rec.SOUND) continue;
            Rec.In in = new Rec.In(rec.data());
            String name = in.text();
            if (!name.contains("music") && !name.contains("records.") && when - rec.tick > 60) continue;
            int had = voices.size();
            sound(name, in.f32(), in.f32(), in.f32(), in.f32(), in.f32(), in.u8() == 1);
            if (voices.size() == had) continue;
            Note v = voices.get(had);
            v.at = (when - rec.tick - rec.part / 250.0) * Video.SOUND_RATE / 20 * v.step / speed();
            if (v.at >= v.tone.left.length) voices.remove(had);
        }
    }
    /** Slow motion is deep and fast motion high, as far as that still sounds like something. */
    private double speed() { return Math.max(.4, Math.min(2.5, part.speed)); }

    @Override public void sound(String name, float volume, float pitch, float x, float y, float z, boolean near) {
        SoundPool pool = game.getSoundManager().get(new Identifier(name));
        if (pool == null || voices.size() > 200) return;
        Sound sound = pool.get();
        if (sound == SoundManager.MISSING_SOUND) return;
        Tone tone = tones.computeIfAbsent(sound.getLocation(), this::read);
        if (tone.left.length == 0) return;
        Note v = new Note();
        v.tone = tone;
        SoundCategory category = pool.getCategory();
        // Not the master volume: someone who plays with the sound off still wants to hear the video.
        float set = 1;
        if (category != null && category != SoundCategory.MASTER) set *= game.options.getSoundCategoryVolume(category);
        v.gain = Math.max(0, Math.min(1, (float) (volume * sound.getVolume()))) * set;
        v.step = Math.max(.5, Math.min(2, pitch * sound.getPitch())) * tone.rate / Video.SOUND_RATE * speed();
        v.group = category == null ? 0 : Math.min(category.ordinal(), Project.VOICE - 1);
        v.reach = 16 * Math.max(1, volume);
        v.x = x; v.y = y; v.z = z; v.near = near;
        if (v.gain > 0) voices.add(v);
    }

    /** The sound for one frame, for someone at x, y, z who looks along a yaw. frame counts through the whole video, when is the moment of the clip. */
    byte[] next(long frame, double when, double[] ear, double from, double to) {
        int count = (int) ((frame + 1) * Video.SOUND_RATE / fps - frame * Video.SOUND_RATE / fps);
        float[] left = new float[count], right = new float[count];
        for (Iterator<Note> i = voices.iterator(); i.hasNext();) {
            Note v = i.next();
            float l = v.gain * part.volumes[v.group], r = l;
            if (v.near) {
                double dx = v.x - ear[0], dy = v.y - ear[1], dz = v.z - ear[2], far = Math.sqrt(dx * dx + dy * dy + dz * dz);
                double loud = Math.max(0, 1 - far / v.reach), yaw = Math.toRadians(ear[3]);
                double side = far < .3 ? 0 : (-dx * Math.cos(yaw) - dz * Math.sin(yaw)) / far;   // 1 is to the right
                l *= (float) (loud * Math.sqrt((1 - .8 * side) / 2) * 1.2);
                r *= (float) (loud * Math.sqrt((1 + .8 * side) / 2) * 1.2);
            }
            int size = v.tone.left.length;
            for (int n = 0; n < count; n++) {
                int at = (int) v.at;
                if (at >= size) break;
                float t = (float) (v.at - at);
                int then = Math.min(size - 1, at + 1);
                left[n] += (v.tone.left[at] * (1 - t) + v.tone.left[then] * t) * l;
                right[n] += (v.tone.right[at] * (1 - t) + v.tone.right[then] * t) * r;
                v.at += v.step;
            }
            if (v.at >= size) i.remove();
        }
        Voice.Track said = source.track();
        if (!said.empty() && part.volumes[Project.VOICE] > 0) {
            double at = when * Voice.TICK, step = Voice.RATE / (double) Video.SOUND_RATE * part.speed;
            float gain = part.volumes[Project.VOICE];
            for (int n = 0; n < count; n++, at += step) { float v = said.sample(at) * gain; left[n] += v; right[n] += v; }
        }
        byte[] out = new byte[count * 4];
        for (int n = 0; n < count; n++) {
            float all = part.mute ? 0 : part.volume * (float) (from + (to - from) * n / count);
            int a = soft(left[n] * all), b = soft(right[n] * all);
            out[n * 4] = (byte) a; out[n * 4 + 1] = (byte) (a >> 8); out[n * 4 + 2] = (byte) b; out[n * 4 + 3] = (byte) (b >> 8);
        }
        return out;
    }
    /** Many hits at once bend at the top instead of crackling. */
    private static int soft(float v) {
        float a = Math.abs(v);
        if (a > 24000) a = 24000 + 8700 * (float) Math.tanh((a - 24000) / 8700);
        return Math.round(Math.copySign(Math.min(32767, a), v));
    }

    private Tone read(Identifier id) {
        Tone tone = new Tone();
        tone.left = tone.right = new short[0];
        CodecJOrbis codec = new CodecJOrbis();
        try (InputStream in = game.getResourceManager().getResource(id).asStream()) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] some = new byte[8192];
            for (int n; (n = in.read(some)) > 0;) all.write(some, 0, n);
            byte[] bytes = all.toByteArray();
            URL url = new URL(null, "goresound:clip.ogg", new URLStreamHandler() {
                @Override protected URLConnection openConnection(URL u) {
                    return new URLConnection(u) {
                        @Override public void connect() { }
                        @Override public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
                    };
                }
            });
            if (!codec.initialize(url)) return tone;
            SoundBuffer buffer = codec.readAll();
            if (buffer == null || buffer.audioData == null) return tone;
            int channels = buffer.audioFormat.getChannels(), count = buffer.audioData.length / 2 / channels;
            boolean big = buffer.audioFormat.isBigEndian();
            short[] left = new short[count], right = channels == 1 ? left : new short[count];
            for (int i = 0; i < count; i++) for (int c = 0; c < Math.min(2, channels); c++) {
                int at = (i * channels + c) * 2, lo = buffer.audioData[at + (big ? 1 : 0)] & 255, hi = buffer.audioData[at + (big ? 0 : 1)];
                (c == 0 ? left : right)[i] = (short) (hi << 8 | lo);
            }
            tone.left = left; tone.right = right; tone.rate = buffer.audioFormat.getSampleRate();
        } catch (IOException | RuntimeException odd) { /* a pack without this sound */ }
        finally { codec.cleanup(); }
        return tone;
    }
}
