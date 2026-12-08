package com.nanagokyuu.ultrahard

import com.nanagokyuu.ultrahard.ai.WorldAi
import com.nanagokyuu.ultrahard.ai.alliance.AllianceManager
import com.nanagokyuu.ultrahard.ai.combat.UndeadMovement
import com.nanagokyuu.ultrahard.ai.executor.AllianceMemberGoal
import com.nanagokyuu.ultrahard.ai.executor.TemporaryBlockManager
import com.nanagokyuu.ultrahard.ai.executor.WebProjectileManager
import com.nanagokyuu.ultrahard.animation.MobAction
import com.nanagokyuu.ultrahard.animation.MobActionBroadcaster
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import java.util.EnumSet
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.ai.goal.Goal
import net.minecraft.world.entity.monster.Creeper
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton
import net.minecraft.world.phys.Vec3

/**
 * Java Mixin 与战斗管线调用怪物联盟 AI 的统一轻门面。
 * 彻底废弃旧版多入口 tickXxx 导航抢方向盘与正面砍盾取消机制，
 * 全部收束到 [AllianceManager] 联盟调度与每怪唯一的 [AllianceMemberGoal] 执行大脑。
 */
object UltraHardAi {
	/** 构造结束后在服务端为符合阵营的怪物挂载避阳、浮游与唯一联盟执行大脑。 */
	@JvmStatic
	fun attachAllianceBehavior(mob: Mob) {
		if (mob.level().isClientSide()) return
		WorldAi.registerUndeadShelter(mob)
		if (mob is AbstractSkeleton) {
			UndeadMovement.registerSwimming(mob)
		}
		if (AllianceManager.classifyFaction(mob) != null) {
			mob.goalSelector.addGoal(2, AllianceMemberGoal(mob))
		}
		if (mob is Creeper) {
			mob.goalSelector.addGoal(2, CreeperCommittedAdvanceGoal(mob))
		}
	}

	@JvmStatic
	fun tryUndeadBackwardJump(mob: Mob): Unit = UndeadMovement.tryBackwardJump(mob)

	@JvmStatic
	fun trySkeletonBackwardJump(skeleton: AbstractSkeleton): Unit = UndeadMovement.tryBackwardJump(skeleton, true)

	@JvmStatic
	fun shouldIgnoreHostileRetaliation(mob: Mob, target: LivingEntity): Boolean =
		AllianceManager.shouldIgnoreAlliedRetaliation(mob, target)

	@JvmStatic
	fun recordPlayerDamage(mob: Mob, player: ServerPlayer, damage: Float): Unit =
		AllianceManager.onMemberDamagedByPlayer(mob, player, damage)

	@JvmStatic
	fun shouldPrioritizeNearbyPlayer(mob: Mob): Boolean = WorldAi.shouldPrioritizeNearbyPlayer(mob)

	@JvmStatic
	fun isNearbyPlayer(mob: Mob, player: LivingEntity?): Boolean = WorldAi.isNearbyPlayer(mob, player)

	fun clearAll() {
		AllianceManager.clearAll()
		WorldAi.clearAll()
		UndeadMovement.clearAll()
		TemporaryBlockManager.clearAll()
		WebProjectileManager.clearAll()
	}

	/**
	 * 非互斥苦力怕膨胀紧逼 Goal（不占任何 Goal.Flag，不与原版 SwellGoal 冲突）：
	 * 苦力怕进入引爆倒计时时保持缓慢贴近目标并触发前倾潜步动作，避免原版一膨胀就原地罚站。
	 */
	private class CreeperCommittedAdvanceGoal(private val creeper: Creeper) : Goal() {
		private var lastLeanTick = Long.MIN_VALUE

		init {
			setFlags(EnumSet.noneOf(Flag::class.java))
		}

		override fun requiresUpdateEveryTick(): Boolean = true

		override fun canUse(): Boolean {
			val level = creeper.level() as? ServerLevel ?: return false
			if (!UltraHardDifficulties.isUltraHard(level) || !creeper.isAlive || creeper.swellDir <= 0) return false
			val target = creeper.target ?: return false
			return target.isAlive && creeper.distanceToSqr(target) in 2.25..25.0
		}

		override fun tick() {
			val level = creeper.level() as? ServerLevel ?: return
			val target = creeper.target ?: return
			val now = level.gameTime
			if (now - lastLeanTick >= 18L) {
				lastLeanTick = now
				MobActionBroadcaster.playAction(level, creeper, MobAction.CREEPER_STALK_LEAN, 20, false)
			}
			if (!creeper.onGround()) return
			val delta = Vec3(target.x - creeper.x, 0.0, target.z - creeper.z)
			val distSqr = delta.lengthSqr()
			if (distSqr > 2.25) {
				val step = delta.normalize().scale(0.055)
				val current = creeper.deltaMovement
				creeper.deltaMovement = Vec3(current.x * 0.65 + step.x, current.y, current.z * 0.65 + step.z)
			}
		}
	}
}
