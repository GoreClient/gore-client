package gg.gore.client.studio;

import java.nio.ByteBuffer;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Bounded, in-memory verification for one locally trusted server/world/viewer binding. No I/O. */
final class GorePeerProofSession {
    static final int MAGIC = 0x47434150; // GCAP
    static final int VERSION = 1, CATALOG = 1, BODY_BYTES = 102;
    static final int MAX_VISIBLE = 64;
    static final long MAX_TTL_MS = 30_000, CLOCK_SKEW_MS = 5_000;
    private static final int BADGE = 4;
    private final Object connection, world;
    private final ECPublicKey trustedServer;
    private final UUID viewer;
    private final byte[] challenge = new byte[32];
    // Exact live entity objects, not peer UUIDs. Never persist, enumerate, or log this state.
    private final Map<Integer, Grant> visible = new LinkedHashMap<>();
    private long lastSequence;
    private boolean closed;

    GorePeerProofSession(Object connection, Object world, UUID viewer, ECPublicKey locallyPinnedServer)
            throws GeneralSecurityException {
        if (connection == null || world == null || viewer == null || locallyPinnedServer == null)
            throw new IllegalArgumentException("Missing trusted relay binding");
        AlgorithmParameters ec = AlgorithmParameters.getInstance("EC");
        ec.init(new ECGenParameterSpec("secp256r1"));
        ECParameterSpec expected = ec.getParameterSpec(ECParameterSpec.class), actual = locallyPinnedServer.getParams();
        if (actual == null || !expected.getCurve().equals(actual.getCurve())
                || !expected.getGenerator().equals(actual.getGenerator()) || !expected.getOrder().equals(actual.getOrder())
                || expected.getCofactor() != actual.getCofactor())
            throw new IllegalArgumentException("Gore proof signer must use P-256");
        this.connection = connection;
        this.world = world;
        this.viewer = viewer;
        this.trustedServer = locallyPinnedServer;
        new SecureRandom().nextBytes(challenge);
    }

    synchronized byte[] challenge() { return closed ? new byte[0] : challenge.clone(); }

    synchronized boolean matches(Object connection, Object world, UUID viewer) {
        return !closed && this.connection == connection && this.world == world && this.viewer.equals(viewer);
    }

    /**
     * Call only from the relay: the tracked entity, ID and UUID must come from the current world,
     * never from the proof. A validated zero look revokes the subject. Ordered connection delivery
     * and a session high-water mark prevent replay even after forget().
     */
    synchronized boolean accept(Object connection, Object world, int trackedId, Object trackedEntity, UUID trackedPlayer,
            byte[] body, byte[] signature, long nowMs, long nowNanos) {
        if (closed || this.connection != connection || this.world != world || trackedId < 0
                || trackedEntity == null || trackedPlayer == null || viewer.equals(trackedPlayer) || body == null || body.length != BODY_BYTES
                || signature == null || signature.length < 8 || signature.length > 72 || nowMs < 0) return false;
        byte[] exactBody = body.clone(), exactSignature = signature.clone();
        if (!canonicalDer(exactSignature)) return false;
        ByteBuffer data = ByteBuffer.wrap(exactBody);
        if (data.getInt() != MAGIC || data.get() != VERSION || data.get() != 0 || data.getShort() != CATALOG) return false;
        byte[] signedChallenge = new byte[32];
        data.get(signedChallenge);
        if (!MessageDigest.isEqual(challenge, signedChallenge) || !viewer.equals(readUuid(data))
                || data.getInt() != trackedId || !trackedPlayer.equals(readUuid(data))) return false;
        long sequence = data.getLong(), issued = data.getLong(), expires = data.getLong();
        int badge = data.get() & 255, cape = data.get() & 255;
        if (sequence <= lastSequence || issued < 0 || issued > nowMs && issued - nowMs > CLOCK_SKEW_MS
                || expires <= issued || expires - issued > MAX_TTL_MS || expires <= nowMs || badge > 1 || cape > 3) return false;
        try {
            Signature verify = Signature.getInstance("SHA256withECDSA");
            verify.initVerify(trustedServer);
            verify.update(exactBody);
            if (!verify.verify(exactSignature)) return false;
        } catch (GeneralSecurityException | IllegalArgumentException failure) { return false; }
        // Advance on every valid authenticated instruction, even if a new offer won't fit.
        lastSequence = sequence;
        if (badge == 0 && cape == 0) {
            Grant prior = visible.get(trackedId);
            if (prior != null && prior.entity == trackedEntity) visible.remove(trackedId);
            return true;
        }
        prune(nowMs, nowNanos);
        if (visible.size() >= MAX_VISIBLE && !visible.containsKey(trackedId)) return false;
        long budget = Math.min(expires - nowMs, expires - issued) * 1_000_000L;
        visible.put(trackedId, new Grant(trackedEntity, (badge == 1 ? BADGE : 0) | cape, expires, nowNanos, budget));
        return true;
    }

    synchronized int look(Object connection, Object world, int trackedId, Object trackedEntity, long nowMs, long nowNanos) {
        if (closed || this.connection != connection || this.world != world || trackedEntity == null) return 0;
        Grant grant = visible.get(trackedId);
        if (grant == null) return 0;
        if (grant.expired(nowMs, nowNanos)) {
            visible.remove(trackedId);
            return 0;
        }
        return grant.entity == trackedEntity ? grant.look : 0;
    }

    synchronized void forget(int trackedId, Object trackedEntity) {
        Grant grant = visible.get(trackedId);
        if (grant != null && grant.entity == trackedEntity) visible.remove(trackedId);
    }

    synchronized void close() {
        closed = true;
        visible.clear();
    }

    static boolean hasBadge(int look) { return (look & BADGE) != 0; }
    static int cape(int look) { return look & 3; }

    private void prune(long nowMs, long nowNanos) {
        for (Iterator<Grant> iterator = visible.values().iterator(); iterator.hasNext();)
            if (iterator.next().expired(nowMs, nowNanos)) iterator.remove();
    }

    private static UUID readUuid(ByteBuffer data) { return new UUID(data.getLong(), data.getLong()); }

    private static boolean canonicalDer(byte[] signature) {
        if (signature[0] != 0x30 || signature[1] != signature.length - 2) return false;
        int offset = 2;
        for (int component = 0; component < 2; component++) {
            if (offset + 2 >= signature.length || signature[offset++] != 2) return false;
            int count = signature[offset++] & 255;
            if (count < 1 || count > 33 || offset + count > signature.length || signature[offset] < 0
                    || signature[offset] == 0 && (count == 1 || signature[offset + 1] >= 0)
                    || count == 33 && signature[offset] != 0) return false;
            offset += count;
        }
        return offset == signature.length;
    }

    private static final class Grant {
        private final Object entity;
        private final int look;
        private final long expires, started, budget;
        Grant(Object entity, int look, long expires, long started, long budget) {
            this.entity = entity;
            this.look = look;
            this.expires = expires;
            this.started = started;
            this.budget = budget;
        }
        boolean expired(long nowMs, long nowNanos) {
            long elapsed = nowNanos - started;
            return nowMs >= expires || elapsed < 0 || elapsed >= budget;
        }
    }
}
