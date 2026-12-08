package com.nanagokyuu.ultrahard.mixin.ai;

import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties;
import net.minecraft.util.RandomSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 超困难生成时有 10% 概率使凋灵骷髅装备弓箭；战术走位统一由联盟 Goal 调度。 */
@Mixin(WitherSkeleton.class)
public abstract class WitherSkeletonCombatMixin {
	@Inject(method = "populateDefaultEquipmentSlots", at = @At("TAIL"))
	private void ultrahard$spawnWithBow(RandomSource random, DifficultyInstance difficulty, CallbackInfo ci) {
		WitherSkeleton self = (WitherSkeleton) (Object) this;
		if (self.level().isClientSide() || !UltraHardDifficulties.isUltraHard(self.level())) return;
		if (random.nextFloat() < 0.10F) {
			self.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
		}
	}
}
