package gg.gore.client.mixin;

import java.util.Map;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.scoreboard.ScoreboardScore;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Scoreboard.class)
interface ScoreboardDataAccess {
    @Accessor("scores") Map<String, Map<ScoreboardObjective, ScoreboardScore>> gore$p05Scores();
}
