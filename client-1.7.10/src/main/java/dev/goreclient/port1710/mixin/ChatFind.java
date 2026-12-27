package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.gui.ChatHistoryScreen;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.gui.screen.game.ChatScreen;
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
abstract class ChatFind extends Screen {
    @Shadow protected TextFieldWidget chatField;
    @Unique private String gore1710$draft;
    @Unique private int gore1710$cursor,gore1710$selection;

    @Inject(method="keyPressed(CI)V",at=@At("HEAD"),cancellable=true)
    private void gore1710$find(char chr,int key,CallbackInfo ci){
        if(!Mod.CHAT.enabled||Mod.CHAT.get(9)==0||key!=Keyboard.KEY_F||!isControlDown())return;
        ci.cancel();
        gore1710$draft=chatField.getText();
        gore1710$cursor=chatField.getCursor();
        gore1710$selection=chatField.getSelectionEnd();
        minecraft.openScreen(new ChatHistoryScreen(this));
    }

    @Inject(method="init()V",at=@At("RETURN"))
    private void gore1710$restore(CallbackInfo ci){
        if(gore1710$draft==null)return;
        chatField.setText(gore1710$draft);
        chatField.setCursor(gore1710$cursor);
        chatField.setSelectionEnd(gore1710$selection);
        gore1710$draft=null;
    }
}
