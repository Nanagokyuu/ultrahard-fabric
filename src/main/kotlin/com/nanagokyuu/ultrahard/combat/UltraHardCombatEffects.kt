package com.nanagokyuu.ultrahard.combat

import com.nanagokyuu.ultrahard.UltraHardMod
import net.minecraft.core.Holder
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.effect.MobEffectCategory
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes

/** 注册超困难战斗与生存专用状态效果（破甲、温饱、禁疗）。 */
object UltraHardCombatEffects {
	/**
	 * 破甲（Sundered）：每级通过原版属性修饰符临时削弱 15% 护甲值（最多 3 层 = -45%）。
	 * 护甲条与状态栏天然可见，让重击与格挡博弈一目了然。
	 */
	val SUNDERED: Holder.Reference<MobEffect> = Registry.registerForHolder(
		BuiltInRegistries.MOB_EFFECT,
		UltraHardMod.id("sundered"),
		SimpleEffect(MobEffectCategory.HARMFUL, 0xB85D3B).addAttributeModifier(
			Attributes.ARMOR,
			UltraHardMod.id("sundered_armor"),
			-0.15,
			AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL,
		),
	)

	/** 温饱（Well Fed）：由滋补汤提供，抵消超困难饥饿加速并提升所有非自然治疗效果 +25%。 */
	val WELL_FED: Holder.Reference<MobEffect> = Registry.registerForHolder(
		BuiltInRegistries.MOB_EFFECT,
		UltraHardMod.id("well_fed"),
		SimpleEffect(MobEffectCategory.BENEFICIAL, 0xE2A84B),
	)

	/** 禁疗压制（Heal Suppressed）：由精英「汲魂」施加，3 秒内大幅压制治疗效果，可被盾牌格挡反制。 */
	val HEAL_SUPPRESSED: Holder.Reference<MobEffect> = Registry.registerForHolder(
		BuiltInRegistries.MOB_EFFECT,
		UltraHardMod.id("heal_suppressed"),
		SimpleEffect(MobEffectCategory.HARMFUL, 0x7A1C32),
	)

	/** 触发静态初始化完成注册。 */
	fun register() {
		SUNDERED
		WELL_FED
		HEAL_SUPPRESSED
	}

	private class SimpleEffect(category: MobEffectCategory, color: Int) : MobEffect(category, color)
}
