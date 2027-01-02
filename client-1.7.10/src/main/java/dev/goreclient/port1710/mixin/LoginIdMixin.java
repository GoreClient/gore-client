package dev.goreclient.port1710.mixin;

import com.mojang.authlib.GameProfile;
import dev.goreclient.port1710.party.NickCheck;
import net.minecraft.network.packet.s2c.login.LoginSuccessS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 1.7.10 throws away the id a server logs you in with. Only kept to tell servers with ids of their own apart. */
@Mixin(LoginSuccessS2CPacket.class)
abstract class LoginIdMixin {
    @Shadow private GameProfile profile;

    @Inject(method = "read", at = @At("RETURN"), require = 1)
    private void gore$id(CallbackInfo callback) { NickCheck.given(profile); }
}
