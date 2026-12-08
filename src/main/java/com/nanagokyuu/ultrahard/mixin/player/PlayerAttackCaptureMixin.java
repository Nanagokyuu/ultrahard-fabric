package com.nanagokyuu.ultrahard.mixin.player;

import com.nanagokyuu.ultrahard.combat.UltraHardCombatPipeline;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在原版 Player.attack 调用 onAttack() 重置攻击冷却之前捕获真实的蓄力比例，
 * 供吸血附魔在 AFTER_DAMAGE 阶段准确判定是否满蓄力。
 */
@Mixin(Player.class)
public abstract class PlayerAttackCaptureMixin {
	@Inject(method = "attack", at = @At("HEAD"))
	private void ultrahard$captureAttackStrength(Entity target, CallbackInfo ci) {
		Player self = (Player) (Object) this;
		if (self instanceof ServerPlayer) {
			UltraHardCombatPipeline.beginPlayerAttack(self.getAttackStrengthScale(0.5F));
		}
	}

	@Inject(method = "attack", at = @At("RETURN"))
	private void ultrahard$clearAttackStrength(Entity target, CallbackInfo ci) {
		if ((Object) this instanceof ServerPlayer) {
			UltraHardCombatPipeline.endPlayerAttack();
		}
	}
}
