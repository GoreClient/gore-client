package gg.gore.client.mixin;

import gg.gore.client.performance.p05.AsciiWidthOwner;
import gg.gore.client.performance.p05.StableScoreOrder;
import java.util.Collection;
import java.util.List;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.scoreboard.ScoreboardScore;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameGui.class)
abstract class ScoreboardLayoutMixin {
    @Unique private static final boolean gore$p05OrderEnabled = Boolean.getBoolean("gore.performance.p05ScoreOrder")
            && !Boolean.getBoolean("gore.performance.p05ScoreOrder.forceOff");
    @Unique private static final boolean gore$p05WidthsEnabled = Boolean.getBoolean("gore.performance.p05TextWidths")
            && !Boolean.getBoolean("gore.performance.p05TextWidths.forceOff");
    @Unique private StableScoreOrder<ScoreboardObjective, ScoreboardScore> gore$p05Order;
    @Unique private AsciiWidthOwner gore$p05Widths;
    @Unique private boolean gore$p05Seen;

    @Inject(method = "render(F)V", at = @At("HEAD"))
    private void gore$p05BeginGui(float delta, CallbackInfo ci) { gore$p05Seen = false; }

    @Inject(method = "render(F)V", at = @At("RETURN"))
    private void gore$p05EndGui(float delta, CallbackInfo ci) {
        if (!gore$p05Seen) {
            if (gore$p05Order != null) gore$p05Order.clear();
            if (gore$p05Widths != null) gore$p05Widths.clear();
        }
    }

    @Redirect(method = "renderScoreboardObjective", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/scoreboard/Scoreboard;getScores(Lnet/minecraft/scoreboard/ScoreboardObjective;)Ljava/util/Collection;"))
    private Collection<ScoreboardScore> gore$p05OrderedScores(Scoreboard board, ScoreboardObjective objective) {
        gore$p05Seen = true;
        if (gore$p05OrderEnabled && board.getClass() == Scoreboard.class) {
            if (gore$p05Order == null) gore$p05Order = new StableScoreOrder<>();
            List<ScoreboardScore> result = gore$p05Order.get(objective, ((ScoreboardDataAccess) board).gore$p05Scores(),
                    ScoreboardScore::get, ScoreboardScore.COMPARATOR);
            if (result != null) return result;
        }
        if (gore$p05Order != null) gore$p05Order.clear();
        return board.getScores(objective);
    }

    @Redirect(method = "renderScoreboardObjective", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/render/TextRenderer;getWidth(Ljava/lang/String;)I"))
    private int gore$p05ScoreWidth(TextRenderer text, String value) {
        if ((!gore$p05WidthsEnabled && !AsciiWidthOwner.ENABLED) || text.getClass() != TextRenderer.class) return text.getWidth(value);
        if (gore$p05Widths == null) gore$p05Widths = new AsciiWidthOwner();
        return gore$p05Widths.measure(text, value, gore$p05WidthsEnabled);
    }
}
