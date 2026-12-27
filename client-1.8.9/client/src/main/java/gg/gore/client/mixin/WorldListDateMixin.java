package gg.gore.client.mixin;

import gg.gore.client.gui.WorldDateText;
import java.text.DateFormat;
import java.util.Date;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Only the date in the singleplayer world list changes. Saved times and sorting stay vanilla. */
@Mixin(targets = "net.minecraft.client.gui.screen.world.SelectWorldScreen$WorldListWidget")
abstract class WorldListDateMixin {
    @Redirect(method = "renderEntry(IIIIII)V", at = @At(value = "INVOKE",
        target = "Ljava/text/DateFormat;format(Ljava/util/Date;)Ljava/lang/String;"), require = 1, allow = 1)
    private String gore$plainDate(DateFormat format, Date date) {
        return WorldDateText.plain(format.format(date));
    }
}
