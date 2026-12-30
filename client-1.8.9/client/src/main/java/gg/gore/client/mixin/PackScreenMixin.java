package gg.gore.client.mixin;

import gg.gore.client.gui.PackRows;
import java.util.List;
import net.minecraft.client.gui.screen.ResourcePacksScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.resourcepack.AppliedResourcePackListWidget;
import net.minecraft.client.gui.screen.resourcepack.AvailableResourcePackListWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Minecraft's own list of resource packs also shows folders and the packs of other clients. */
@Mixin(ResourcePacksScreen.class)
public abstract class PackScreenMixin extends Screen {
    @Shadow private List availablePacks;
    @Shadow private List appliedPacks;
    @Shadow private AvailableResourcePackListWidget availablePacksWidget;
    @Shadow private AppliedResourcePackListWidget appliedPacksWidget;
    @Unique private PackRows gore$rows;

    @Inject(method = "init()V", at = @At("RETURN"), require = 1)
    private void gore$lists(CallbackInfo callback) {
        if (gore$rows == null) gore$rows = new PackRows((ResourcePacksScreen) (Object) this);
        gore$rows.lists(availablePacks, appliedPacks, availablePacksWidget, appliedPacksWidget);
    }

    @Inject(method = "render(IIF)V", at = @At("HEAD"), require = 1)
    private void gore$update(int mouseX, int mouseY, float delta, CallbackInfo callback) {
        if (gore$rows != null) gore$rows.update();
    }

    @Inject(method = "render(IIF)V", at = @At("RETURN"), require = 1)
    private void gore$look(int mouseX, int mouseY, float delta, CallbackInfo callback) {
        if (gore$rows != null) gore$rows.look(mouseX, mouseY, width, height, (x, y, w, h) -> {
            fillGradient(x - 4, y - 4, x + w + 4, y + h + 4, 0xF0100010, 0xF0100010);
            fillGradient(x - 4, y - 4, x + w + 4, y - 3, 0xFF5000A0, 0xFF5000A0);
            fillGradient(x - 4, y + h + 3, x + w + 4, y + h + 4, 0xFF28005A, 0xFF28005A);
            fillGradient(x - 4, y - 4, x - 3, y + h + 4, 0xFF5000A0, 0xFF28005A);
            fillGradient(x + w + 3, y - 4, x + w + 4, y + h + 4, 0xFF5000A0, 0xFF28005A);
        });
    }

    @Override public void removed() {
        super.removed();
        if (gore$rows != null) gore$rows.close();
    }
}
