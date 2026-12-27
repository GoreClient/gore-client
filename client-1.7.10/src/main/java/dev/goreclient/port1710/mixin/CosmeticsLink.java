package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.GoreCloudCosmetics;
import javax.crypto.SecretKey;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Feather 1.7.10 Connection lacks an encrypted flag. Record only a successful
 * encryption setup on this exact connection. Never read/copy the secret. */
@Mixin(Connection.class)
abstract class CosmeticsLink implements GoreCloudCosmetics.EncryptedLink {
    @Unique private volatile boolean gore1710$encrypted;

    @Inject(method="setupEncryption(Ljavax/crypto/SecretKey;)V",at=@At("RETURN"),require=1,allow=1)
    private void gore1710$afterEncrypt(SecretKey key,CallbackInfo ci){gore1710$encrypted=true;}

    @Override public boolean gore1710$encrypted(){return gore1710$encrypted;}
}
