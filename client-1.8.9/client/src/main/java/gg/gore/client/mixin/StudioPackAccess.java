package gg.gore.client.mixin;
import net.minecraft.client.Minecraft;
import java.io.File;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
@Mixin(Minecraft.class)
public interface StudioPackAccess {
    @Accessor("resourcePacksDir") File gore$packs();
}
