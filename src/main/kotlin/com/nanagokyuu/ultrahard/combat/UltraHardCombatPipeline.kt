package com.nanagokyuu.ultrahard.combat

import com.nanagokyuu.ultrahard.UltraHardAi
import com.nanagokyuu.ultrahard.ai.alliance.AllianceManager
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import com.nanagokyuu.ultrahard.elite.EliteMob
import com.nanagokyuu.ultrahard.equipment.UltraHardEquipment
import com.nanagokyuu.ultrahard.events.UltraHardKillStreak
import com.nanagokyuu.ultrahard.events.UltraHardLifesteal
import com.nanagokyuu.ultrahard.raid.UltraHardRaidContribution
import com.nanagokyuu.ultrahard.survival.CampfireRespite
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.effect.MobEffectCategory
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.boss.enderdragon.EnderDragon
import net.minecraft.world.entity.boss.wither.WitherBoss
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.entity.monster.Ravager
import net.minecraft.world.entity.monster.illager.Vindicator
import net.minecraft.world.entity.monster.piglin.PiglinBrute
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton
import net.minecraft.world.entity.monster.warden.Warden
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball
import net.minecraft.world.item.component.BlocksAttacks

/**
 * 无损战斗管线：
 * - 通过 LivingEntityDamageMixin 直接改写 hurtServer 输入伤害，绝不再返回 false 破坏原版击退/横扫/耐久/怪物特效；
 * - 统一结算破甲（Sunder）、精准招架（Perfect Parry）、金甲神圣净化、战意、吸血与精英原型反制。
 */
object UltraHardCombatPipeline {
	private val capturedAttackStrength = ThreadLocal.withInitial { -1.0f }

	@JvmStatic
	fun beginPlayerAttack(strengthScale: Float) {
		capturedAttackStrength.set(strengthScale)
	}

	@JvmStatic
	fun endPlayerAttack() {
		capturedAttackStrength.remove()
	}

	@JvmStatic
	fun modifyIncomingDamage(
		entity: LivingEntity,
		level: ServerLevel,
		source: DamageSource,
		amount: Float,
	): Float {
		if (!UltraHardDifficulties.isUltraHard(level)) return amount

		// 雪球命中「炽焰」精英：即使雪球原版伤害为 0，也会造成真实水系反制伤害并熄灭炽焰。
		if (entity is Mob && source.directEntity is Snowball && EliteMob.isBlazing(entity)) {
			EliteMob.extinguishBlazing(entity, level)
			return maxOf(amount, 4.0f)
		}

		if (amount <= 0.0f) return amount

		val attacker = resolveAttacker(source)
		// 高档战意减免常规敌对伤害（Boss 豁免），绝不放大护甲承伤。
		if (entity is ServerPlayer && isHostile(attacker) && !isBoss(attacker)) {
			val multiplier = UltraHardKillStreak.incomingDamageMultiplier(entity)
			return amount * multiplier
		}

		// 怪物联盟内部友伤减免（默认 80% 减伤 = 乘以 0.2f；同盟反内斗同时禁止内讧，保留孤立骷髅射苦力怕刷唱片）
		var adjusted = amount
		if (entity is Mob && attacker != null) {
			adjusted *= AllianceManager.friendlyFireMultiplier(attacker, entity)
		}

		// 精英原型受击修正（如「重甲」正面减伤 / 破防易伤、「暗影」光灵箭反制）
		if (entity is Mob && EliteMob.isElite(entity)) {
			return EliteMob.modifyIncomingDamage(entity, level, source, adjusted)
		}

		return adjusted
	}

	/**
	 * 精准招架判定：在盾牌进入有效格挡后的短时间窗口内挡住攻击，免除本次盾牌耐久消耗、
	 * 震退并短暂眩晕近战敌人，同时奖励玩家战意值。
	 */
	@JvmStatic
	fun tryPerfectParry(
		player: ServerPlayer,
		level: ServerLevel,
		source: DamageSource,
		blocksAttacks: BlocksAttacks,
		blockedDamage: Float,
	): Boolean {
		if (!UltraHardDifficulties.isUltraHard(level) || blockedDamage <= 0.0f) return false
		val config = UltraHardConfigs.values
		if (!CombatMath.isWithinParryWindow(player.ticksUsingItem, blocksAttacks.blockDelayTicks(), config.parryWindowTicks)) {
			return false
		}

		level.playSound(null, player.x, player.y, player.z, SoundEvents.ANVIL_LAND, player.soundSource, 0.45f, 1.75f)
		level.playSound(null, player.x, player.y, player.z, SoundEvents.AMETHYST_BLOCK_CHIME, player.soundSource, 0.7f, 1.35f)
		level.sendParticles(ParticleTypes.ELECTRIC_SPARK, player.x, player.y + 1.1, player.z, 12, 0.35, 0.35, 0.35, 0.08)
		level.sendParticles(ParticleTypes.CRIT, player.x, player.y + 1.1, player.z, 6, 0.25, 0.25, 0.25, 0.06)

		val direct = source.directEntity
		if (direct is LivingEntity && direct !== player && direct.isAlive) {
			val dx = player.x - direct.x
			val dz = player.z - direct.z
			direct.knockback(0.65, dx, dz, source, blockedDamage)
			direct.addEffect(MobEffectInstance(MobEffects.SLOWNESS, 25, 3, false, true, true))
			direct.addEffect(MobEffectInstance(MobEffects.WEAKNESS, 40, 1, false, true, true))
			if (direct is Mob && EliteMob.isElite(direct)) {
				EliteMob.onEliteParried(direct, player, level)
			}
		}

		UltraHardKillStreak.onPerfectParry(player)
		player.sendOverlayMessage(Component.translatable("message.ultrahard.perfect_parry"))
		return true
	}

	@JvmStatic
	fun modifyHealing(entity: LivingEntity, amount: Float): Float {
		if (amount <= 0.0f || entity !is ServerPlayer) return amount
		if (!UltraHardDifficulties.isUltraHard(entity.level())) return amount
		val wellFed = entity.hasEffect(UltraHardCombatEffects.WELL_FED)
		val suppressed = entity.hasEffect(UltraHardCombatEffects.HEAL_SUPPRESSED)
		val multiplier = UltraHardEquipment.healingMultiplier(entity, wellFed, suppressed)
		return amount * multiplier
	}

	@JvmStatic
	fun modifyAddedEffect(entity: LivingEntity, effect: MobEffectInstance): MobEffectInstance {
		if (entity !is ServerPlayer || !UltraHardDifficulties.isUltraHard(entity.level())) return effect
		if (effect.isInfiniteDuration || effect.effect.value().category != MobEffectCategory.HARMFUL) return effect
		val multiplier = UltraHardEquipment.debuffDurationMultiplier(entity)
		if (multiplier >= 0.999f) return effect
		return effect.withScaledDuration(multiplier)
	}

	fun onAfterDamage(
		entity: LivingEntity,
		source: DamageSource,
		damageTaken: Float,
		blocked: Boolean,
	) {
		val level = entity.level() as? ServerLevel ?: return
		if (!UltraHardDifficulties.isUltraHard(level)) return

		val attacker = resolveAttacker(source)

		if (entity is ServerPlayer) {
			if (!blocked && damageTaken > 0.0f) {
				CampfireRespite.recordHurt(entity, level.gameTime)
				UltraHardKillStreak.onPlayerHurt(entity, damageTaken)
				if (attacker is Mob && isHeavySunderAttacker(attacker)) {
					applySunder(entity)
				}
				if (attacker is Mob && EliteMob.isElite(attacker)) {
					EliteMob.onEliteHitTarget(attacker, entity, damageTaken)
				}
			} else if (blocked && attacker is Mob && EliteMob.isElite(attacker)) {
				EliteMob.onEliteBlocked(attacker, entity, level)
			}
			return
		}

		val playerAttacker = attacker as? ServerPlayer
		if (playerAttacker != null && entity !== playerAttacker && isHostile(entity) && !blocked && damageTaken > 0.0f) {
			if (entity is Mob) {
				UltraHardAi.recordPlayerDamage(entity, playerAttacker, damageTaken)
				if (EliteMob.isElite(entity)) {
					EliteMob.onEliteDamagedByPlayer(entity, playerAttacker, source, damageTaken)
				}
			}
			UltraHardRaidContribution.recordDamage(entity, playerAttacker)
			val captured = capturedAttackStrength.get()
			if (captured >= 0.0f) {
				UltraHardLifesteal.queueLifesteal(playerAttacker, level, source, damageTaken, captured)
			}
		}
	}

	fun applySunder(player: ServerPlayer) {
		val config = UltraHardConfigs.values
		val current = player.getEffect(UltraHardCombatEffects.SUNDERED)?.amplifier
		val nextAmp = CombatMath.nextSunderAmplifier(current, config.sunderMaxStacks)
		player.addEffect(
			MobEffectInstance(
				UltraHardCombatEffects.SUNDERED,
				config.sunderDurationTicks,
				nextAmp,
				false,
				true,
				true,
			),
		)
	}

	private fun isHeavySunderAttacker(mob: Mob): Boolean =
		mob is Vindicator || mob is Ravager || mob is WitherSkeleton || mob is PiglinBrute || EliteMob.isPredator(mob)

	private fun resolveAttacker(source: DamageSource): Entity? =
		source.entity ?: (source.directEntity as? Projectile)?.owner ?: source.directEntity

	private fun isHostile(entity: Entity?): Boolean = entity is Enemy || entity is Monster

	private fun isBoss(entity: Entity?): Boolean = entity is EnderDragon || entity is WitherBoss || entity is Warden
}
