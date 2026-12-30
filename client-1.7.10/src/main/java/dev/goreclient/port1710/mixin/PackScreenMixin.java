package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.gui.PackRows;
import java.util.List;
import net.minecraft.client.gui.screen.menu.resourcepacks.ResourcePacksScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.resourcepacks.SelectedResourcePackListWidget;
import net.minecraft.client.gui.screen.menu.resourcepacks.AvailableResourcePackListWidget;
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
    @Shadow private List selectedPacks;
    @Shadow private AvailableResourcePackListWidget availablePacksWidget;
    @Shadow private SelectedResourcePackListWidget selectedPacksWidget;
    @Unique private PackRows gore1710$rows;

    @Inject(method = "init()V", at = @At("RETURN"), require = 1)
    private void gore1710$lists(CallbackInfo callback) {
        if (gore1710$rows == null) gore1710$rows = new PackRows((ResourcePacksScreen) (Object) this);
        gore1710$rows.lists(availablePacks, selectedPacks, availablePacksWidget, selectedPacksWidget);
    }

    @Inject(method = "render(IIF)V", at = @At("HEAD"), require = 1)
    private void gore1710$update(int mouseX, int mouseY, float delta, CallbackInfo callback) {
        if (gore1710$rows != null) gore1710$rows.update();
    }

    @Inject(method = "render(IIF)V", at = @At("RETURN"), require = 1)
    private void gore1710$look(int mouseX, int mouseY, float delta, CallbackInfo callback) {
        if (gore1710$rows != null) gore1710$rows.look(mouseX, mouseY, width, height, (x, y, w, h) -> {
            fillGradient(x - 4, y - 4, x + w + 4, y + h + 4, 0xF0100010, 0xF0100010);
            fillGradient(x - 4, y - 4, x + w + 4, y - 3, 0xFF5000A0, 0xFF5000A0);
            fillGradient(x - 4, y + h + 3, x + w + 4, y + h + 4, 0xFF28005A, 0xFF28005A);
            fillGradient(x - 4, y - 4, x - 3, y + h + 4, 0xFF5000A0, 0xFF28005A);
            fillGradient(x + w + 3, y - 4, x + w + 4, y + h + 4, 0xFF5000A0, 0xFF28005A);
        });
    }

    @Override public void removed() {
        super.removed();
        if (gore1710$rows != null) gore1710$rows.close();
    }
}
