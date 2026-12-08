package com.nanagokyuu.ultrahard.events

import com.nanagokyuu.ultrahard.UltraHardMod
import com.nanagokyuu.ultrahard.UltraHardPlayerState
import com.nanagokyuu.ultrahard.combat.CombatMath
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import com.nanagokyuu.ultrahard.elite.EliteMob
import com.nanagokyuu.ultrahard.network.CombatExperiencePayload
import java.util.UUID
import java.util.WeakHashMap
import kotlin.math.ceil
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.boss.enderdragon.EnderDragon
import net.minecraft.world.entity.boss.wither.WitherBoss
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.entity.monster.warden.Warden
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.level.GameType

/**
 * 战意（Battle Momentum）与本命战斗磨炼系统。
 * 修复旧版忘记调用 register() 导致整个系统沦为死代码的缺陷，并升级为即时正反馈 + 长线里程碑双轨模型。
 */
internal object UltraHardKillStreak {
	private val MOMENTUM_SPEED_ID = UltraHardMod.id("momentum_speed")
	private val MOMENTUM_ATTACK_SPEED_ID = UltraHardMod.id("momentum_attack_speed")

	private data class MomentumState(
		var value: Int = 0,
		var lastCombatTick: Long = Long.MIN_VALUE,
		var lastDecayTick: Long = Long.MIN_VALUE,
	)

	private val momentumStates = HashMap<UUID, MomentumState>()
	private val previousGameModes = HashMap<UUID, GameType>()
	private val syncedExperience = WeakHashMap<ServerPlayer, CombatExperiencePayload>()

	fun register() {
		ServerLivingEntityEvents.AFTER_DEATH.register { entity, source ->
			if (entity is ServerPlayer) {
				val wasUltraHard = UltraHardDifficulties.isUltraHard(entity.level())
				val experience = lifeCombatExperience(entity)
				val peakTier = CombatMath.momentumTier(currentMomentum(entity))
				resetAll(
					entity,
					if (wasUltraHard && (experience > 0 || peakTier > 0)) {
						Component.translatable("message.ultrahard.combat_life_summary", experience, peakTier)
					} else null,
				)
				return@register
			}
			if (entity.level() !is ServerLevel || !UltraHardDifficulties.isUltraHard(entity.level())) return@register
			if (!isHostile(entity)) return@register
			val killer = resolvePlayerKiller(source) ?: return@register
			if (killer.isCreative || killer.isSpectator) return@register
			onHostileKilled(killer, entity)
		}
	}

	fun currentMomentum(player: ServerPlayer): Int = momentumStates[player.uuid]?.value ?: 0

	fun currentTier(player: ServerPlayer): Int = CombatMath.momentumTier(currentMomentum(player))

	/** 高档战意带来的常规敌对伤害减免倍率（1.0 ～ 0.85）。 */
	fun incomingDamageMultiplier(player: ServerPlayer): Float =
		CombatMath.momentumIncomingDamageMultiplier(currentMomentum(player))

	/** 精准招架成功时立刻奖励战意，带来极强即时爽感。 */
	fun onPerfectParry(player: ServerPlayer) {
		if (!UltraHardDifficulties.isUltraHard(player.level()) || player.isCreative || player.isSpectator) return
		addMomentum(player, UltraHardConfigs.values.momentumParryGain)
	}

	/** 受到有效伤害时小幅回落战意。 */
	fun onPlayerHurt(player: ServerPlayer, damage: Float) {
		if (damage < 1.0f || !UltraHardDifficulties.isUltraHard(player.level())) return
		val state = momentumStates[player.uuid] ?: return
		if (state.value <= 0) return
		state.value = (state.value - UltraHardConfigs.values.momentumHurtLoss).coerceAtLeast(0)
		state.lastCombatTick = player.level().gameTime
		applyMomentumAttributes(player, state.value)
		syncCombatExperience(player)
	}

	/** 每 tick 驱动脱战后的平滑衰减与属性同步。 */
	fun tick(player: ServerPlayer, currentTick: Long) {
		val state = momentumStates[player.uuid] ?: return
		if (state.value <= 0) {
			applyMomentumAttributes(player, 0)
			return
		}
		val delay = UltraHardConfigs.values.momentumDecayDelayTicks.toLong()
		if (currentTick - state.lastCombatTick >= delay && currentTick - state.lastDecayTick >= 20L) {
			state.value = (state.value - 2).coerceAtLeast(0)
			state.lastDecayTick = currentTick
			applyMomentumAttributes(player, state.value)
			syncCombatExperience(player)
		}
	}

	fun syncCombatExperience(player: ServerPlayer) {
		if (!ServerPlayNetworking.canSend(player, CombatExperiencePayload.TYPE)) return
		val config = UltraHardConfigs.values
		val experience = lifeCombatExperience(player)
		val momentum = currentMomentum(player)
		val tier = CombatMath.momentumTier(momentum)
		val active = UltraHardDifficulties.isUltraHard(player.level()) && !player.isCreative && !player.isSpectator && player.isAlive
		val payload = CombatExperiencePayload(momentum, tier, experience, config.killDamageExperienceCap, active)
		if (syncedExperience[player] == payload) return
		ServerPlayNetworking.send(player, payload)
		syncedExperience[player] = payload
	}

	private fun onHostileKilled(player: ServerPlayer, entity: Entity) {
		val config = UltraHardConfigs.values
		val isEliteKill = entity is net.minecraft.world.entity.Mob && EliteMob.isElite(entity)
		val momentumGain = when {
			isBoss(entity) -> CombatMath.MAX_MOMENTUM
			isEliteKill -> config.momentumEliteKillGain
			else -> config.momentumKillGain
		}
		addMomentum(player, momentumGain)
		addLifeExperience(player, entity)
	}

	private fun addMomentum(player: ServerPlayer, delta: Int) {
		if (delta <= 0) return
		val state = momentumStates.getOrPut(player.uuid) { MomentumState() }
		val oldTier = CombatMath.momentumTier(state.value)
		state.value = (state.value + delta).coerceIn(0, CombatMath.MAX_MOMENTUM)
		state.lastCombatTick = player.level().gameTime
		val newTier = CombatMath.momentumTier(state.value)
		applyMomentumAttributes(player, state.value)
		syncCombatExperience(player)
		if (newTier > oldTier) {
			player.level().sendParticles(
				ParticleTypes.ENCHANTED_HIT,
				player.x,
				player.y + player.bbHeight * 0.6,
				player.z,
				8 + newTier * 2,
				0.35,
				0.4,
				0.35,
				0.05,
			)
			player.sendOverlayMessage(
				Component.translatable("message.ultrahard.momentum_tier_up", newTier, state.value),
			)
		}
	}

	private fun addLifeExperience(player: ServerPlayer, entity: Entity) {
		val state = player as UltraHardPlayerState
		val oldExperience = state.ultrahardGetLifeCombatExperience()
		val config = UltraHardConfigs.values
		val baseXp = if (isBoss(entity)) 1_000 else ceil((entity as LivingEntity).maxHealth.toDouble()).toInt().coerceIn(0, 100)
		val gainedExperience = baseXp + EliteMob.bonusExperience(entity)
		val newExperience = (oldExperience + gainedExperience).coerceAtMost(config.killDamageExperienceCap)
		state.ultrahardSetLifeCombatExperience(newExperience)
		syncCombatExperience(player)

		val interval = config.killDamageExperienceMilestone
		if (newExperience / interval > oldExperience / interval) {
			player.level().sendParticles(
				ParticleTypes.SOUL_FIRE_FLAME,
				player.x,
				player.y + player.bbHeight * 0.5,
				player.z,
				10,
				0.35,
				0.5,
				0.35,
				0.04,
			)
			player.sendOverlayMessage(
				Component.translatable("message.ultrahard.combat_milestone", newExperience, config.killDamageExperienceCap),
			)
		}
	}

	private fun applyMomentumAttributes(player: ServerPlayer, momentum: Int) {
		val bonus = CombatMath.momentumSpeedBonus(momentum)
		val speedAttr = player.getAttribute(Attributes.MOVEMENT_SPEED)
		val attackSpeedAttr = player.getAttribute(Attributes.ATTACK_SPEED)
		if (bonus <= 0.0) {
			speedAttr?.removeModifier(MOMENTUM_SPEED_ID)
			attackSpeedAttr?.removeModifier(MOMENTUM_ATTACK_SPEED_ID)
		} else {
			speedAttr?.addOrUpdateTransientModifier(
				AttributeModifier(MOMENTUM_SPEED_ID, bonus, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
			)
			attackSpeedAttr?.addOrUpdateTransientModifier(
				AttributeModifier(MOMENTUM_ATTACK_SPEED_ID, bonus, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
			)
		}
	}

	private fun lifeCombatExperience(player: ServerPlayer): Int =
		(player as UltraHardPlayerState).ultrahardGetLifeCombatExperience()

	private fun resetAll(player: ServerPlayer, message: Component? = null) {
		(player as UltraHardPlayerState).ultrahardSetLifeCombatExperience(0)
		momentumStates.remove(player.uuid)
		applyMomentumAttributes(player, 0)
		syncCombatExperience(player)
		if (message != null) player.sendSystemMessage(message)
	}

	private fun resolvePlayerKiller(source: net.minecraft.world.damagesource.DamageSource): ServerPlayer? {
		(source.entity as? ServerPlayer)?.let { return it }
		val projectile = source.directEntity as? Projectile ?: return null
		return projectile.owner as? ServerPlayer
	}

	fun trackGameMode(player: ServerPlayer) {
		val mode = player.gameMode()
		val previous = previousGameModes.put(player.uuid, mode)
		if (mode == GameType.CREATIVE || mode == GameType.SPECTATOR) {
			if (previous != mode || lifeCombatExperience(player) > 0 || currentMomentum(player) > 0) {
				resetAll(player)
			}
		}
	}

	fun clear(player: ServerPlayer) {
		if (lifeCombatExperience(player) > 0 || currentMomentum(player) > 0) resetAll(player)
		else applyMomentumAttributes(player, 0)
	}

	fun clearOffline(playerIds: Set<UUID>) {
		previousGameModes.keys.removeIf { it !in playerIds }
		momentumStates.keys.removeIf { it !in playerIds }
	}

	fun clearAll() {
		previousGameModes.clear()
		momentumStates.clear()
		syncedExperience.clear()
	}

	private fun isHostile(entity: Entity?): Boolean = entity is Enemy || entity is Monster

	private fun isBoss(entity: Entity): Boolean = entity is EnderDragon || entity is WitherBoss || entity is Warden
}
