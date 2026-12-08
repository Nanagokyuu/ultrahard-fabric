package com.nanagokyuu.ultrahard.events

import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.enchantment.UltraHardEnchantments
import java.util.UUID
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.enchantment.EnchantmentHelper

/**
 * 吸血附魔结算模块。
 * 接收由 PlayerAttackCaptureMixin 在原版重置攻击计时前捕获的真实蓄力值，彻底修复原版吸血永远无法触发的问题。
 */
internal object UltraHardLifesteal {
	private val lifestealStates = HashMap<UUID, LifestealState>()

	private data class LifestealState(
		var pendingHealing: Float = 0.0f,
		var lastTriggerTick: Long = Long.MIN_VALUE,
	)

	fun queueLifesteal(
		player: ServerPlayer,
		level: ServerLevel,
		source: net.minecraft.world.damagesource.DamageSource,
		damage: Float,
		capturedAttackStrength: Float,
	) {
		if (damage <= 0.0f) return
		// 只有玩家本人的满蓄力近战直接命中才触发吸血（放宽至 >= 0.9f 与原版暴击/横扫满蓄力判定一致）。
		if (source.directEntity !== player || capturedAttackStrength < 0.9f) return

		val enchantment = level.registryAccess()
			.lookupOrThrow(Registries.ENCHANTMENT)
			.getOrThrow(UltraHardEnchantments.LIFESTEAL)
		val levelValue = EnchantmentHelper.getItemEnchantmentLevel(enchantment, player.mainHandItem)
		if (levelValue <= 0) return

		val config = UltraHardConfigs.values
		val healingRatio = when {
			levelValue >= config.lifestealMaximumRatioLevel -> config.lifestealMaximumRatio
			else -> config.lifestealBaseRatio * (levelValue + 1)
		}
		val healing = damage * healingRatio
		val state = lifestealStates.getOrPut(player.uuid) { LifestealState() }
		val currentTick = level.gameTime
		if (state.lastTriggerTick != Long.MIN_VALUE && currentTick - state.lastTriggerTick < config.lifestealCooldownTicks) {
			return
		}
		state.pendingHealing = maxOf(state.pendingHealing, healing)
	}

	fun tick(player: ServerPlayer, currentTick: Long) {
		val state = lifestealStates[player.uuid] ?: return
		if (!player.isAlive) {
			lifestealStates.remove(player.uuid)
			return
		}
		if (state.pendingHealing <= 0.0f) return
		if (state.lastTriggerTick != Long.MIN_VALUE && currentTick - state.lastTriggerTick < UltraHardConfigs.values.lifestealCooldownTicks) {
			return
		}

		val healing = state.pendingHealing
		player.heal(healing)
		state.pendingHealing = 0.0f
		state.lastTriggerTick = currentTick
	}

	fun clear(player: ServerPlayer) {
		lifestealStates.remove(player.uuid)
	}

	fun clearOffline(playerIds: Set<UUID>) {
		lifestealStates.keys.removeIf { it !in playerIds }
	}

	fun clearAll() {
		lifestealStates.clear()
	}
}
