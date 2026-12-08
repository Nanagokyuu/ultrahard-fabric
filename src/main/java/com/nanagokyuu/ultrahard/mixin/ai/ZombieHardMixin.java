package com.nanagokyuu.ultrahard.mixin.ai;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.monster.zombie.Zombie;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 将僵尸的困难难度分支兼容到超困难；编队与协同行为统一由 AllianceMemberGoal 驱动。
 */
@Mixin(Zombie.class)
public abstract class ZombieHardMixin {
	@ModifyExpressionValue(
			method = {"hurtServer", "killedEntity"},
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/server/level/ServerLevel;getDifficulty()Lnet/minecraft/world/Difficulty;"
			)
	)
	private Difficulty ultrahard$serverLevelAsHard(Difficulty original) {
		return UltraHardDifficulties.asHardCompatible(original);
	}

	@ModifyExpressionValue(
			method = "populateDefaultEquipmentSlots",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/level/Level;getDifficulty()Lnet/minecraft/world/Difficulty;"
			)
	)
	private Difficulty ultrahard$levelAsHard(Difficulty original) {
		return UltraHardDifficulties.asHardCompatible(original);
	}
}
