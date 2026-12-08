package com.nanagokyuu.ultrahard.mixin.ai;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nanagokyuu.ultrahard.config.UltraHardConfigs;
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * 保留困难难度下的武器目标选择，并按配置调整超困难箭矢散布；射击站位与错位走位由联盟 Goal 统一调度。
 */
@Mixin(AbstractSkeleton.class)
public abstract class AbstractSkeletonHardMixin {
	@ModifyExpressionValue(
			method = "reassessWeaponGoal",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/level/Level;getDifficulty()Lnet/minecraft/world/Difficulty;"
			)
	)
	private Difficulty ultrahard$asHard(Difficulty original) {
		return UltraHardDifficulties.asHardCompatible(original);
	}

	@ModifyArg(
			method = "performRangedAttack",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/entity/projectile/Projectile;spawnProjectileUsingShoot(Lnet/minecraft/world/entity/projectile/Projectile;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/item/ItemStack;DDDFF)Lnet/minecraft/world/entity/projectile/Projectile;"
			),
			index = 7
	)
	private float ultrahard$improveArrowAccuracy(float original) {
		AbstractSkeleton self = (AbstractSkeleton) (Object) this;
		return UltraHardDifficulties.isUltraHard(self.level())
				? UltraHardConfigs.getValues().getSkeletonArrowInaccuracy()
				: original;
	}
}
