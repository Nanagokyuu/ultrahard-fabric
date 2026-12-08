package com.nanagokyuu.ultrahard.mixin.combat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.nanagokyuu.ultrahard.combat.UltraHardCombatPipeline;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 无损接入原版伤害、格挡招架、治疗与负面状态施加管线。
 * 不再取消外层 hurtServer 返回 false，完整保留击退、横扫、火焰附加、武器耐久与怪物附带效果。
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityDamageMixin {
	@ModifyVariable(method = "hurtServer", at = @At("HEAD"), argsOnly = true)
	private float ultrahard$adjustIncomingDamage(
			float amount,
			@Local(argsOnly = true) ServerLevel level,
			@Local(argsOnly = true) DamageSource source
	) {
		LivingEntity self = (LivingEntity) (Object) this;
		return UltraHardCombatPipeline.modifyIncomingDamage(self, level, source, amount);
	}

	@WrapOperation(
			method = "applyItemBlocking",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/item/component/BlocksAttacks;hurtBlockingItem(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/InteractionHand;F)V"
			)
	)
	private void ultrahard$perfectParryShieldHook(
			BlocksAttacks instance,
			Level level,
			ItemStack stack,
			LivingEntity entity,
			InteractionHand hand,
			float blockedDamage,
			Operation<Void> original,
			@Local(argsOnly = true) ServerLevel serverLevel,
			@Local(argsOnly = true) DamageSource source
	) {
		if (entity instanceof ServerPlayer player
				&& UltraHardCombatPipeline.tryPerfectParry(player, serverLevel, source, instance, blockedDamage)) {
			// 精准招架免除本次盾牌耐久消耗。
			return;
		}
		original.call(instance, level, stack, entity, hand, blockedDamage);
	}

	@ModifyVariable(method = "heal", at = @At("HEAD"), argsOnly = true)
	private float ultrahard$scaleHealing(float amount) {
		return UltraHardCombatPipeline.modifyHealing((LivingEntity) (Object) this, amount);
	}

	@ModifyVariable(
			method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
			at = @At("HEAD"),
			argsOnly = true
	)
	private MobEffectInstance ultrahard$purifyHarmfulEffect(MobEffectInstance effect) {
		return UltraHardCombatPipeline.modifyAddedEffect((LivingEntity) (Object) this, effect);
	}
}
