package com.nanagokyuu.ultrahard.mixin.difficulty;

import com.llamalad7.mixinextras.sugar.Local;
import com.nanagokyuu.ultrahard.combat.CombatMath;
import com.nanagokyuu.ultrahard.config.UltraHardConfigs;
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.BrushItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.TridentItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 在物品栈耐久变化入口按浮点数倍率（默认 1.5x）无偏折算消耗，不修改最大耐久或维修配方；
 * 真正豁免金制工具与金制护甲（修复原先误用 GOLD_TOOL_MATERIALS 导致金工具未豁免的缺陷）。
 */
@Mixin(ItemStack.class)
public abstract class ToolArmorDurabilityMixin {
	@ModifyVariable(
			method = "processDurabilityChange",
			at = @At("HEAD"),
			argsOnly = true
	)
	private int ultrahard$scaleToolAndArmorDamage(
			int amount,
			@Local(argsOnly = true) ServerLevel level
	) {
		ItemStack stack = (ItemStack) (Object) this;
		if (amount <= 0 || !UltraHardDifficulties.isUltraHard(level) || !isAffected(stack)) {
			return amount;
		}
		float multiplier = UltraHardConfigs.getValues().getDurabilityDamageMultiplier();
		return CombatMath.INSTANCE.scaleDurabilityDamage(amount, multiplier, level.getRandom().nextFloat());
	}

	private static boolean isAffected(ItemStack stack) {
		if (isGold(stack)) {
			return false;
		}

		return stack.is(ItemTags.HEAD_ARMOR)
				|| stack.is(ItemTags.CHEST_ARMOR)
				|| stack.is(ItemTags.LEG_ARMOR)
				|| stack.is(ItemTags.FOOT_ARMOR)
				|| stack.has(DataComponents.TOOL)
				|| stack.has(DataComponents.BLOCKS_ATTACKS)
				|| stack.is(ItemTags.SWORDS)
				|| stack.is(ItemTags.AXES)
				|| stack.is(ItemTags.HOES)
				|| stack.is(ItemTags.PICKAXES)
				|| stack.is(ItemTags.SHOVELS)
				|| isDurableTool(stack.getItem());
	}

	private static boolean isGold(ItemStack stack) {
		return stack.is(Items.GOLDEN_SWORD)
				|| stack.is(Items.GOLDEN_PICKAXE)
				|| stack.is(Items.GOLDEN_AXE)
				|| stack.is(Items.GOLDEN_SHOVEL)
				|| stack.is(Items.GOLDEN_HOE)
				|| stack.is(Items.GOLDEN_HELMET)
				|| stack.is(Items.GOLDEN_CHESTPLATE)
				|| stack.is(Items.GOLDEN_LEGGINGS)
				|| stack.is(Items.GOLDEN_BOOTS);
	}

	private static boolean isDurableTool(Item item) {
		return item instanceof BowItem
				|| item instanceof CrossbowItem
				|| item instanceof TridentItem
				|| item instanceof FishingRodItem
				|| item instanceof ShearsItem
				|| item instanceof FlintAndSteelItem
				|| item instanceof BrushItem
				|| item instanceof MaceItem
				|| item instanceof ShieldItem;
	}
}
