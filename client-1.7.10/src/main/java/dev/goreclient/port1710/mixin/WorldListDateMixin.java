package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.gui.WorldDateText;
import java.text.DateFormat;
import java.util.Date;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Only the date in the singleplayer world list changes. Saved times and sorting stay vanilla. */
@Mixin(targets="net.minecraft.client.gui.screen.menu.world.SelectWorldScreen__WorldListWidget")
abstract class WorldListDateMixin {
    @Redirect(method="renderEntry(IIIILnet/minecraft/client/render/vertex/Tesselator;II)V",at=@At(value="INVOKE",
        target="Ljava/text/DateFormat;format(Ljava/util/Date;)Ljava/lang/String;",remap=false),require=1,allow=1)
    private String gore$plainDate(DateFormat format,Date date){return WorldDateText.plain(format.format(date));}
}
