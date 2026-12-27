package gg.gore.client.mixin;

import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.living.ArmorStandEntity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.scoreboard.team.Team;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * A name tag needs only the name. Vanilla also builds the chat version of it (click action, and a tooltip with the
 * id written out as NBT) for every visible player and floating text on every frame, and throws that away.
 */
@Mixin(LivingEntityRenderer.class)
abstract class PlainPlayerNameMixin {
    @Redirect(method = "renderNameTag(Lnet/minecraft/entity/living/LivingEntity;DDD)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/entity/living/LivingEntity;getDisplayName()Lnet/minecraft/text/Text;"), require = 1, allow = 1)
    private Text gore$plainName(LivingEntity subject) {
        if (subject.getClass() == ArmorStandEntity.class) return new LiteralText(subject.getName());
        if (!(subject instanceof PlayerEntity)) return subject.getDisplayName();
        return new LiteralText(Team.getMemberDisplayName(subject.getScoreboardTeam(), subject.getName()));
    }
}
