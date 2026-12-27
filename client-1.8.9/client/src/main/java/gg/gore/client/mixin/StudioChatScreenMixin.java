package gg.gore.client.mixin;

import gg.gore.client.gui.ChatHistoryScreen;
import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import org.lwjgl.input.Keyboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChatScreen.class)
abstract class StudioChatScreenMixin extends Screen {
    @Shadow protected TextFieldWidget chatField;
    @Unique private String gore$draft;
    @Unique private int gore$cursor,gore$selection;

    @Inject(method="keyPressed(CI)V",at=@At("HEAD"),cancellable=true)
    private void gore$find(char chr,int key,CallbackInfo ci){
        if(!Mod.CHAT.enabled||Mod.CHAT.get(9)==0||key!=Keyboard.KEY_F||!isControlDown())return;
        ci.cancel();
        gore$draft=chatField.getText();
        gore$cursor=chatField.getCursor();
        gore$selection=chatField.getSelectionEnd();
        minecraft.openScreen(new ChatHistoryScreen(this));
    }

    @Inject(method="init()V",at=@At("RETURN"))
    private void gore$restore(CallbackInfo ci){
        if(gore$draft==null)return;
        chatField.setText(gore$draft);
        chatField.setCursor(gore$cursor);
        chatField.setSelectionEnd(gore$selection);
        gore$draft=null;
    }
}
