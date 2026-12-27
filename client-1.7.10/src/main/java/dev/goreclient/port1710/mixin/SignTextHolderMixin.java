package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.SignTextLists;
import net.minecraft.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(SignBlockEntity.class)
abstract class SignTextHolderMixin implements SignTextLists.Holder {
    @Unique private SignTextLists.Entry gore1710$text;

    @Override public SignTextLists.Entry gore1710$text() { return gore1710$text; }
    @Override public void gore1710$text(SignTextLists.Entry entry) { gore1710$text = entry; }
}
