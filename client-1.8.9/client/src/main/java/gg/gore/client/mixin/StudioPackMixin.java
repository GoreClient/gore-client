package gg.gore.client.mixin;
import gg.gore.client.studio.StudioConfig;
import java.io.File;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(Minecraft.class)
abstract class StudioPackMixin {
    @Redirect(method="init",at=@At(value="FIELD",target="Lnet/minecraft/client/Minecraft;resourcePacksDir:Ljava/io/File;"))
    private File gore$packDirectory(Minecraft game){
        File original=((StudioPackAccess)(Object)game).gore$packs();
        if(!StudioConfig.separatePacksEarly())return original;
        File separate=new File(original.getParentFile(),"gore-resourcepacks");
        return separate.isDirectory()||separate.mkdirs()?separate:original;
    }
}
