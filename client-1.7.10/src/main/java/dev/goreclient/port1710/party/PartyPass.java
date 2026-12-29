package dev.goreclient.port1710.party;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Base64;

/** Proof of a checked Minecraft account, from the cosmetics sign-in. Memory only. Holds no Microsoft or Mojang credential. */
public final class PartyPass {
    final String id, name;
    final long expires;
    private final String key, seal;
    private final PrivateKey signer;

    public PartyPass(String id, String name, String key, long expires, String seal, PrivateKey signer) {
        this.id = id; this.name = name; this.key = key; this.expires = expires; this.seal = seal; this.signer = signer;
    }

    boolean valid() { return expires > System.currentTimeMillis() / 1000L; }

    String header() {
        JsonObject o = new JsonObject();
        o.addProperty("id", id); o.addProperty("name", name); o.addProperty("key", key);
        o.addProperty("expires", expires); o.addProperty("seal", seal);
        return encode(o.toString().getBytes(StandardCharsets.UTF_8));
    }

    String sign(String nonce) throws GeneralSecurityException { return signText("gore:party:connect:v1:" + nonce + ":" + id); }

    String signText(String text) throws GeneralSecurityException {
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(signer);
        s.update(text.getBytes(StandardCharsets.UTF_8));
        return encode(s.sign());
    }

    static String encode(byte[] value) { return Base64.getUrlEncoder().withoutPadding().encodeToString(value); }
}
