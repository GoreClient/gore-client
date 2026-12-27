package gg.gore.menu.mixin;

import gg.gore.menu.GoreTitle;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.menu.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep vanilla init, native button actions and ordinary child-screen return targets. */
@Mixin(TitleScreen.class)
abstract class GoreTitleMixin extends Screen {
    @Shadow private String outdatedGpuWarning;
    @Unique private GoreTitle gore$title;

    @Inject(method="init()V",at=@At("RETURN"))
    private void gore$init(CallbackInfo ci){
        gore$title=null;
        if(minecraft.isDemo() || (outdatedGpuWarning!=null&&!outdatedGpuWarning.isEmpty())
                || Boolean.getBoolean("gore.menu.vanilla"))return;
        gore$title=GoreTitle.create(minecraft,this,buttons);
    }

    @Inject(method="render(IIF)V",at=@At("HEAD"),cancellable=true)
    private void gore$paint(int x,int y,float delta,CallbackInfo ci) throws java.io.IOException {
        if(gore$title!=null){
            if(!gore$title.usable()){gore$title=null;return;}
            ci.cancel();
            ButtonWidget nativeAction=gore$title.render(x,y);
            if(nativeAction!=null)buttonClicked(nativeAction);
        }
    }

    @Inject(method="mouseClicked(III)V",at=@At("HEAD"),cancellable=true)
    private void gore$press(int x,int y,int button,CallbackInfo ci) throws java.io.IOException {
        if(gore$title==null)return;
        ci.cancel();
        if(button==0){
            ButtonWidget nativeAction=gore$title.click(x,y);
            if(nativeAction!=null)buttonClicked(nativeAction);
        }
    }

    @Inject(method="keyPressed(CI)V",at=@At("HEAD"),cancellable=true)
    private void gore$key(char typed,int key,CallbackInfo ci) throws java.io.IOException {
        if(gore$title==null)return;
        ci.cancel();
        ButtonWidget nativeAction=gore$title.key(key);
        if(nativeAction!=null)buttonClicked(nativeAction);
    }
}
