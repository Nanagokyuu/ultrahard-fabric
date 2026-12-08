package com.nanagokyuu.ultrahard.ai.executor

import com.nanagokyuu.ultrahard.ai.WorldAi
import com.nanagokyuu.ultrahard.ai.alliance.AllianceManager
import com.nanagokyuu.ultrahard.ai.alliance.AllianceTaskAllocator
import com.nanagokyuu.ultrahard.ai.alliance.AssignedTask
import com.nanagokyuu.ultrahard.ai.alliance.SignalType
import com.nanagokyuu.ultrahard.ai.alliance.TaskRole
import com.nanagokyuu.ultrahard.ai.alliance.TaskSubRole
import com.nanagokyuu.ultrahard.animation.MobAction
import com.nanagokyuu.ultrahard.animation.MobActionBroadcaster
import com.nanagokyuu.ultrahard.combat.UltraHardCombatPipeline
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import java.util.EnumSet
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.AreaEffectCloud
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.ai.goal.Goal
import net.minecraft.world.entity.monster.Blaze
import net.minecraft.world.entity.monster.Creeper
import net.minecraft.world.entity.monster.EnderMan
import net.minecraft.world.entity.monster.Ravager
import net.minecraft.world.entity.monster.Witch
import net.minecraft.world.entity.monster.illager.Evoker
import net.minecraft.world.entity.monster.illager.Pillager
import net.minecraft.world.entity.monster.illager.Vindicator
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton
import net.minecraft.world.entity.monster.spider.CaveSpider
import net.minecraft.world.entity.monster.spider.Spider
import net.minecraft.world.entity.monster.zombie.Zombie
import net.minecraft.world.entity.projectile.EvokerFangs
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.entity.projectile.arrow.Arrow
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownSplashPotion
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.world.item.alchemy.Potions
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

/**
 * 联盟成员唯一统一大脑执行 Goal：
 * 读取 AllianceManager 为本实体颁发的唯一 AssignedTask，执行清晰的「前摇 -> 执行 -> 后摇」动作，
 * 并在常规近战贴脸或普通拉弓窗口主动让权给原版攻击 Goal，彻底根除旧版导航抢方向盘与停攻抽搐！
 */
class AllianceMemberGoal(private val mob: Mob) : Goal() {
	private enum class Phase { IDLE, WINDUP, EXECUTE, RECOVER }

	private var activeRole: TaskRole? = null
	private var phase = Phase.IDLE
	private var phaseEndsAt = 0L
	private var specialCooldownUntil = 0L
	private var repathAt = 0L
	private var lockedDir: Vec3 = Vec3.ZERO
	private var lockedPoint: Vec3? = null
	private var siegeBlockedTicks = 0
	private var wallStunUntil = 0L

	init {
		setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK))
	}

	override fun requiresUpdateEveryTick(): Boolean = true

	override fun canUse(): Boolean {
		val level = mob.level() as? ServerLevel ?: return false
		if (!UltraHardDifficulties.isUltraHard(level) || !mob.isAlive || WorldAi.isSheltering(mob)) return false
		val now = level.gameTime

		// 劫掠兽撞墙晕眩期间必须接管控制以展示晕头转向硬直！
		if (now < wallStunUntil) {
			activeRole = TaskRole.BREACHER_FLUSH
			return true
		}

		// 苦力怕膨胀期不抢 SwellGoal 的 MOVE 权（由非互斥辅助逻辑负责紧逼）
		if (mob is Creeper && mob.swellDir > 0) return false

		val alliance = AllianceManager.allianceOf(mob) ?: return false
		val task = alliance.tasks[mob.uuid] ?: return false
		if (now < alliance.disruptedUntil && task.role != TaskRole.EVADE_BLAST) return false

		val target = alliance.sharedTarget?.get()?.takeIf { it.isAlive && !it.isCreative && !it.isSpectator && it.level() === level }

		// 是否需要本次接管导航与动作？
		val shouldTakeControl = when (task.role) {
			TaskRole.EVADE_BLAST -> true
			TaskRole.PATROL_ESCORT -> target == null && shouldEscortCommander(alliance)
			TaskRole.BODYGUARD -> target != null && shouldBodyguard(alliance, task, target)
			TaskRole.MEDIC_SUPPORT -> target != null && canRunSupport(alliance, task, target, now)
			TaskRole.INTERRUPTER -> target != null && mob.distanceToSqr(target) > 5.0
			TaskRole.OVERWATCH_SNIPER -> target != null && shouldRunSniperAction(level, alliance, task, target, now)
			TaskRole.BREACHER_FLUSH -> target != null && shouldRunBreacher(level, alliance, task, target, now)
			TaskRole.FLANK_AMBUSHER -> target != null && shouldRunFlanker(level, target, now)
			TaskRole.VANGUARD_PIN -> target != null && shouldRunVanguard(level, alliance, target, now)
		}

		if (shouldTakeControl) {
			activeRole = task.role
		}
		return shouldTakeControl
	}

	override fun canContinueToUse(): Boolean {
		val level = mob.level() as? ServerLevel ?: return false
		if (!UltraHardDifficulties.isUltraHard(level) || !mob.isAlive || WorldAi.isSheltering(mob)) return false
		val now = level.gameTime
		if (now < wallStunUntil) return true
		if (mob is Creeper && mob.swellDir > 0) return false

		val alliance = AllianceManager.allianceOf(mob) ?: return false
		val task = alliance.tasks[mob.uuid] ?: return false
		if (task.role != activeRole) return false
		if (now < alliance.disruptedUntil && task.role != TaskRole.EVADE_BLAST) return false

		// 处于技能前摇或执行窗口时保持完整连贯性不被半途打断
		if (phase == Phase.WINDUP || phase == Phase.EXECUTE) return now <= phaseEndsAt + 5L

		val target = alliance.sharedTarget?.get()?.takeIf { it.isAlive && !it.isCreative && !it.isSpectator && it.level() === level }
		return when (task.role) {
			TaskRole.EVADE_BLAST -> true
			TaskRole.PATROL_ESCORT -> target == null && shouldEscortCommander(alliance)
			TaskRole.BODYGUARD -> target != null && shouldBodyguard(alliance, task, target)
			TaskRole.MEDIC_SUPPORT -> target != null && canRunSupport(alliance, task, target, now)
			TaskRole.INTERRUPTER -> target != null && mob.distanceToSqr(target) > 5.0
			TaskRole.OVERWATCH_SNIPER -> target != null && phase != Phase.IDLE
			TaskRole.BREACHER_FLUSH -> target != null && shouldRunBreacher(level, alliance, task, target, now)
			TaskRole.FLANK_AMBUSHER -> target != null && (phase != Phase.IDLE || mob.distanceToSqr(target) > 7.5)
			TaskRole.VANGUARD_PIN -> target != null && (phase != Phase.IDLE || shouldRunVanguard(level, alliance, target, now))
		}
	}

	override fun start() {
		phase = Phase.IDLE
		repathAt = 0L
	}

	override fun stop() {
		phase = Phase.IDLE
		lockedPoint = null
		activeRole = null
		if (mob.isUsingItem && mob is AbstractSkeleton) {
			mob.stopUsingItem()
		}
		mob.navigation.stop()
	}

	override fun tick() {
		val level = mob.level() as? ServerLevel ?: return
		val now = level.gameTime

		// 劫掠兽撞墙晕眩硬直（纯演出 + 暂停移动，让玩家舒服输出！）
		if (now < wallStunUntil) {
			mob.navigation.stop()
			if (now % 5L == 0L) {
				level.sendParticles(ParticleTypes.LARGE_SMOKE, mob.x, mob.y + 1.8, mob.z, 2, 0.3, 0.15, 0.3, 0.01)
			}
			return
		}

		val alliance = AllianceManager.allianceOf(mob) ?: return
		val task = alliance.tasks[mob.uuid] ?: return
		val target = alliance.sharedTarget?.get()?.takeIf { it.isAlive && it.level() === level }
		val isCmd = mob.uuid == alliance.commanderId

		when (task.role) {
			TaskRole.EVADE_BLAST -> tickEvadeBlast(level, alliance, task, now)
			TaskRole.PATROL_ESCORT -> tickPatrolEscort(alliance, now)
			TaskRole.BODYGUARD -> if (target != null) tickBodyguard(alliance, task, target, now)
			TaskRole.MEDIC_SUPPORT -> if (target != null) tickMedicSupport(level, alliance, task, target, now, isCmd)
			TaskRole.INTERRUPTER -> if (target != null) tickInterrupter(level, target, now, isCmd)
			TaskRole.OVERWATCH_SNIPER -> if (target != null) tickSniper(level, alliance, task, target, now, isCmd)
			TaskRole.BREACHER_FLUSH -> if (target != null) tickBreacher(level, alliance, task, target, now, isCmd)
			TaskRole.FLANK_AMBUSHER -> if (target != null) tickFlanker(level, target, task, now, isCmd)
			TaskRole.VANGUARD_PIN -> if (target != null) tickVanguard(level, alliance, target, now, isCmd)
		}
	}

	// ── 1. 巡逻编队（PATROL_ESCORT） ──
	private fun shouldEscortCommander(alliance: AllianceManager.MobAlliance): Boolean {
		val cmd = alliance.commander() ?: return false
		if (cmd === mob) return false
		val distSq = mob.distanceToSqr(cmd)
		return distSq in 20.0..484.0
	}

	private fun tickPatrolEscort(alliance: AllianceManager.MobAlliance, now: Long) {
		val cmd = alliance.commander() ?: return
		if (now < repathAt) return
		repathAt = now + 20L
		val angle = (Math.floorMod(mob.id, 6) * Math.PI / 3.0)
		val dest = cmd.position().add(cos(angle) * 3.5, 0.0, sin(angle) * 3.5)
		mob.navigation.moveTo(dest.x, dest.y, dest.z, 1.0)
	}

	// ── 2. 紧急避爆（EVADE_BLAST） ──
	private fun tickEvadeBlast(level: ServerLevel, alliance: AllianceManager.MobAlliance, task: AssignedTask, now: Long) {
		val creeper = task.focusEntityId?.let { alliance.members[it]?.get() }
		val dangerPos = creeper?.position()
			?: alliance.signals.firstOrNull { it.type == SignalType.CREEPER_ARMED }?.let { Vec3(it.x, it.y, it.z) }
			?: return
		if (now < repathAt) return
		repathAt = now + 8L
		val away = horizontalDir(mob.position().subtract(dangerPos))
		val safeSpot = mob.position().add(away.scale(6.0))
		mob.navigation.moveTo(safeSpot.x, safeSpot.y, safeSpot.z, 1.35)
	}

	// ── 3. 贴身护卫救场（BODYGUARD） ──
	private fun shouldBodyguard(alliance: AllianceManager.MobAlliance, task: AssignedTask, target: ServerPlayer): Boolean {
		val protectee = task.focusEntityId?.let { alliance.members[it]?.get() }?.takeIf { it.isAlive } ?: return false
		if (protectee === mob) return false
		// 若自己已经在玩家与被保护者之间且贴近玩家，立刻交回近战迎击！
		val guardPoint = protectee.position().lerp(target.position(), 0.45)
		return mob.position().distanceToSqr(guardPoint) > 3.5 && mob.distanceToSqr(target) > 5.0
	}

	private fun tickBodyguard(alliance: AllianceManager.MobAlliance, task: AssignedTask, target: ServerPlayer, now: Long) {
		val protectee = task.focusEntityId?.let { alliance.members[it]?.get() }?.takeIf { it.isAlive } ?: return
		mob.lookControl.setLookAt(target, 30f, 30f)
		if (now < repathAt) return
		repathAt = now + 10L
		val interceptPoint = protectee.position().lerp(target.position(), 0.45)
		mob.navigation.moveTo(interceptPoint.x, interceptPoint.y, interceptPoint.z, 1.32)
	}

	// ── 4. 战地支援与控场（MEDIC_SUPPORT：女巫 & 唤魔者） ──
	private fun canRunSupport(alliance: AllianceManager.MobAlliance, task: AssignedTask, target: ServerPlayer, now: Long): Boolean {
		if (mob is Witch) {
			if (now >= specialCooldownUntil) {
				val ally = findSupportAlly(alliance, task)
				if (ally != null || mob.distanceToSqr(target) <= 49.0) return true
			}
			return mob.distanceToSqr(target) < 42.0
		}
		if (mob is Evoker) {
			if (now >= specialCooldownUntil && (mob.distanceToSqr(target) <= 22.0 || alliance.liveMembers().size >= 2)) return true
			return mob.distanceToSqr(target) < 49.0
		}
		return false
	}

	private fun tickMedicSupport(
		level: ServerLevel,
		alliance: AllianceManager.MobAlliance,
		task: AssignedTask,
		target: ServerPlayer,
		now: Long,
		isCmd: Boolean,
	) {
		if (mob is Witch) {
			val ally = findSupportAlly(alliance, task)
			if (ally != null && now >= specialCooldownUntil && mob.distanceToSqr(ally) <= 256.0) {
				specialCooldownUntil = now + 90L
				mob.lookControl.setLookAt(ally, 30f, 30f)
				val potion = if (ally.health < ally.maxHealth * 0.72f) Potions.HEALING else Potions.SWIFTNESS
				throwPotionAt(level, mob, ally, potion)
				MobActionBroadcaster.playAction(level, mob, MobAction.COMMAND_POINT, 14, isCmd)
				return
			}
			// 玩家切后排进入 7 格内：抛出一瓶 3 秒滞留腐化毒雾（AreaEffectCloud）封位并后撤 + 求救！
			if (mob.distanceToSqr(target) <= 49.0 && now >= specialCooldownUntil) {
				specialCooldownUntil = now + 150L
				spawnBlightCloud(level, mob, target.position())
				AllianceManager.emitSignal(level, mob, SignalType.DISTRESS, mob.position(), 70L)
				val away = horizontalDir(mob.position().subtract(target.position()))
				val back = mob.position().add(away.scale(7.0))
				mob.navigation.moveTo(back.x, back.y, back.z, 1.18)
				return
			}
			if (mob.distanceToSqr(target) < 42.0 && now >= repathAt) {
				repathAt = now + 15L
				val away = horizontalDir(mob.position().subtract(target.position()))
				val back = mob.position().add(away.scale(6.0))
				mob.navigation.moveTo(back.x, back.y, back.z, 1.15)
			}
		} else if (mob is Evoker) {
			// 玩家贴脸 4.5 格内：释放 6 枚防身尖牙环并后撤！
			if (mob.distanceToSqr(target) <= 22.0 && now >= specialCooldownUntil) {
				specialCooldownUntil = now + 140L
				spawnDefensiveFangRing(level, mob)
				MobActionBroadcaster.playAction(level, mob, MobAction.RALLY_HOWL, 18, isCmd)
				AllianceManager.emitSignal(level, mob, SignalType.DISTRESS, mob.position(), 70L)
				val away = horizontalDir(mob.position().subtract(target.position()))
				val back = mob.position().add(away.scale(7.5))
				mob.navigation.moveTo(back.x, back.y, back.z, 1.15)
				return
			}
			// 每 10 秒引导金色抗性战旗光环支援同盟！
			if (now >= specialCooldownUntil) {
				specialCooldownUntil = now + 200L
				val allies = alliance.liveMembers().filter { it !== mob && it.distanceToSqr(mob) <= 196.0 }.take(3)
				if (allies.isNotEmpty()) {
					MobActionBroadcaster.playAction(level, mob, MobAction.COMMAND_POINT, 20, isCmd)
					for (ally in allies) {
						ally.addEffect(MobEffectInstance(MobEffects.RESISTANCE, 80, 0, false, true, true))
						com.nanagokyuu.ultrahard.ai.alliance.AllianceSignalBus.drawSignalArc(level, mob, ally, SignalType.AVENGE)
					}
					level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.EVOKER_PREPARE_SUMMON, mob.soundSource, 0.7f, 1.2f)
				}
			}
		}
	}

	private fun findSupportAlly(alliance: AllianceManager.MobAlliance, task: AssignedTask): Mob? {
		val requested = task.focusEntityId?.let { alliance.members[it]?.get() }?.takeIf { it.isAlive && it !== mob }
		if (requested != null) return requested
		return alliance.liveMembers()
			.filter { it !== mob && it.health < it.maxHealth * 0.75f && it.distanceToSqr(mob) <= 256.0 }
			.minByOrNull { it.health / it.maxHealth }
	}

	// ── 5. 打断回血突袭（INTERRUPTER） ──
	private fun tickInterrupter(level: ServerLevel, target: ServerPlayer, now: Long, isCmd: Boolean) {
		mob.lookControl.setLookAt(target, 35f, 35f)
		val distSq = mob.distanceToSqr(target)
		if (mob is Spider && distSq in 16.0..85.0 && now >= specialCooldownUntil && mob.sensing.hasLineOfSight(target)) {
			specialCooldownUntil = now + 100L
			MobActionBroadcaster.playAction(level, mob, MobAction.SPIDER_WEB_SPIT, 14, isCmd)
			WebProjectileManager.launch(level, mob, target.position().add(0.0, 0.5, 0.0))
			return
		}
		if (mob is EnderMan && now >= specialCooldownUntil) {
			tryStartEndermanBlink(level, target, now, isCmd)
			return
		}
		if (now >= repathAt) {
			repathAt = now + 8L
			mob.navigation.moveTo(target, 1.32)
		}
	}

	// ── 6. 高地掩护 & 协同蓄力狙击（OVERWATCH_SNIPER） ──
	private fun shouldRunSniperAction(
		level: ServerLevel,
		alliance: AllianceManager.MobAlliance,
		task: AssignedTask,
		target: ServerPlayer,
		now: Long,
	): Boolean {
		if (mob is Blaze) {
			return mob.health <= mob.maxHealth * 0.45f && now >= specialCooldownUntil && mob.distanceToSqr(target) in 36.0..196.0
		}
		if (mob is Pillager) {
			return mob.isUsingItem && mob.distanceToSqr(target) < 49.0
		}
		if (mob !is AbstractSkeleton || !isBowWielding(mob)) return false
		val distSq = mob.distanceToSqr(target)
		if (distSq !in 30.0..400.0 || !mob.sensing.hasLineOfSight(target)) return false
		// 收到蜘蛛蛛网集火信号（SNIPE_PRIORITY）时冷却减半立刻架狙！
		val effectiveReady = if (task.subRole == TaskSubRole.SNIPE_PRIORITY) specialCooldownUntil - 80L else specialCooldownUntil
		return now >= effectiveReady
	}

	private fun tickSniper(
		level: ServerLevel,
		alliance: AllianceManager.MobAlliance,
		task: AssignedTask,
		target: ServerPlayer,
		now: Long,
		isCmd: Boolean,
	) {
		if (mob is Blaze) {
			if (phase == Phase.IDLE) {
				phase = Phase.WINDUP
				phaseEndsAt = now + 12L
				MobActionBroadcaster.playAction(level, mob, MobAction.RALLY_HOWL, 14, isCmd)
				level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.BLAZE_SHOOT, mob.soundSource, 0.85f, 0.85f)
			} else if (now >= phaseEndsAt) {
				val dir = horizontalDir(target.position().subtract(mob.position()))
				mob.deltaMovement = Vec3(dir.x * 0.65, 0.15, dir.z * 0.65)
				level.sendParticles(ParticleTypes.FLAME, mob.x, mob.y + 0.8, mob.z, 12, 0.4, 0.3, 0.4, 0.05)
				specialCooldownUntil = now + 160L
				phase = Phase.IDLE
			}
			return
		}

		if (mob is Pillager) {
			if (now >= repathAt) {
				repathAt = now + 12L
				val away = horizontalDir(mob.position().subtract(target.position()))
				val dest = mob.position().add(away.scale(4.5))
				mob.navigation.moveTo(dest.x, dest.y, dest.z, 1.12)
			}
			return
		}

		val skeleton = mob as? AbstractSkeleton ?: return
		mob.lookControl.setLookAt(target, 35f, 35f)
		mob.navigation.stop()

		if (phase == Phase.IDLE) {
			// 开始 1.2 秒（24 tick）蓄力狙击前，先检查是否有同盟挡线 -> 广播 LINE_OF_FIRE 让队友侧让射界！
			val blockedAlly = alliance.liveMembers().any { ally ->
				ally !== skeleton && AllianceTaskAllocator.isLineOfFireBlockedByAlly(
					skeleton.x, skeleton.eyeY, skeleton.z,
					target.x, target.eyeY, target.z,
					ally.x, ally.y + ally.bbHeight * 0.5, ally.z,
				)
			}
			if (blockedAlly) {
				AllianceManager.emitSignal(level, skeleton, SignalType.LINE_OF_FIRE, target.position(), 35L)
			}
			phase = Phase.WINDUP
			phaseEndsAt = now + 24L
			MobActionBroadcaster.playAction(level, skeleton, MobAction.SNIPE_AIM, 28, isCmd)
			level.playSound(null, skeleton.x, skeleton.y, skeleton.z, SoundEvents.AMETHYST_BLOCK_CHIME, skeleton.soundSource, 0.7f, 1.45f)
			return
		}

		if (phase == Phase.WINDUP) {
			// 若玩家躲进掩体中断视线，狙击优雅取消，给予走位躲掩体极佳正反馈！
			if (!skeleton.sensing.hasLineOfSight(target)) {
				specialCooldownUntil = now + 60L
				phase = Phase.IDLE
				return
			}
			if (now % 3L == 0L) {
				level.sendParticles(ParticleTypes.ENCHANTED_HIT, skeleton.x, skeleton.eyeY, skeleton.z, 3, 0.18, 0.18, 0.18, 0.02)
			}
			if (now >= phaseEndsAt) {
				fireChargedSnipeArrow(level, skeleton, target)
				specialCooldownUntil = now + 220L
				phase = Phase.IDLE
			}
		}
	}

	private fun fireChargedSnipeArrow(level: ServerLevel, skeleton: AbstractSkeleton, target: ServerPlayer) {
		val arrow = Arrow(level, skeleton, ItemStack(Items.ARROW), skeleton.mainHandItem)
		val dx = target.x - skeleton.x
		val dy = target.getY(0.3333) - arrow.y
		val dz = target.z - skeleton.z
		val horiz = sqrt(dx * dx + dz * dz)
		arrow.setCritArrow(true)
		arrow.setBaseDamage(3.2)
		arrow.shoot(dx, dy + horiz * 0.14, dz, 2.2f, 0.35f)
		level.addFreshEntity(arrow)
		level.playSound(null, skeleton.x, skeleton.y, skeleton.z, SoundEvents.SKELETON_SHOOT, skeleton.soundSource, 1.15f, 0.82f)
		level.sendParticles(ParticleTypes.CRIT, skeleton.x, skeleton.eyeY, skeleton.z, 8, 0.25, 0.25, 0.25, 0.08)
	}

	// ── 7. 破阵逼位（BREACHER_FLUSH：卫道士破盾 / 劫掠兽冲锋 / 双僵尸搭人梯 / 苦力怕潜行破障） ──
	private fun shouldRunBreacher(
		level: ServerLevel,
		alliance: AllianceManager.MobAlliance,
		task: AssignedTask,
		target: ServerPlayer,
		now: Long,
	): Boolean {
		if (task.subRole == TaskSubRole.BOOST_BASE || task.subRole == TaskSubRole.BOOST_JUMPER) {
			return now >= specialCooldownUntil || phase != Phase.IDLE
		}
		if (mob is Vindicator) {
			return (target.isBlocking && mob.distanceToSqr(target) <= 36.0 && now >= specialCooldownUntil) || phase != Phase.IDLE
		}
		if (mob is Ravager) {
			val d = mob.distanceToSqr(target)
			return (d in 30.0..210.0 && mob.sensing.hasLineOfSight(target) && now >= specialCooldownUntil) || phase != Phase.IDLE
		}
		if (mob is Creeper) {
			return mob.distanceToSqr(target) in 12.0..225.0
		}
		return false
	}

	private fun tickBreacher(
		level: ServerLevel,
		alliance: AllianceManager.MobAlliance,
		task: AssignedTask,
		target: ServerPlayer,
		now: Long,
		isCmd: Boolean,
	) {
		// 7a. 双僵尸协同「搭人梯」跳上 2 格高台！
		if (task.subRole == TaskSubRole.BOOST_BASE || task.subRole == TaskSubRole.BOOST_JUMPER) {
			tickZombieBoostPair(level, alliance, task, target, now, isCmd)
			return
		}

		// 7b. 卫道士双手高举斧头破盾重斩！
		if (mob is Vindicator) {
			mob.lookControl.setLookAt(target, 35f, 35f)
			if (phase == Phase.IDLE) {
				phase = Phase.WINDUP
				phaseEndsAt = now + 13L
				mob.navigation.stop()
				MobActionBroadcaster.playAction(level, mob, MobAction.HEAVY_CLEAVE_WINDUP, 18, isCmd)
				level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.VINDICATOR_AMBIENT, mob.soundSource, 1.0f, 0.72f)
				level.sendParticles(ParticleTypes.CRIT, mob.x, mob.y + 1.7, mob.z, 8, 0.3, 0.25, 0.3, 0.05)
			} else if (phase == Phase.WINDUP) {
				if (now >= phaseEndsAt) {
					phase = Phase.EXECUTE
					phaseEndsAt = now + 8L
					val dir = horizontalDir(target.position().subtract(mob.position()))
					mob.deltaMovement = Vec3(dir.x * 0.62, maxOf(mob.deltaMovement.y, 0.16), dir.z * 0.62)
				}
			} else if (phase == Phase.EXECUTE) {
				if (mob.distanceToSqr(target) <= 6.25) {
					mob.doHurtTarget(level, target)
					if (target.isBlocking) {
						// 破盾重斩命中普通举盾时，追加 1 层破甲（精准招架由 LivingEntityDamageMixin 提前弹反眩晕）
						UltraHardCombatPipeline.applySunder(target)
					}
					specialCooldownUntil = now + 90L
					phase = Phase.IDLE
				} else if (now >= phaseEndsAt) {
					specialCooldownUntil = now + 70L
					phase = Phase.IDLE
				}
			}
			return
		}

		// 7c. 劫掠兽 0.9s 刨地咆哮 -> 高速直线冲锋 -> 撞实心墙晕头转向 2 秒！
		if (mob is Ravager) {
			if (phase == Phase.IDLE) {
				phase = Phase.WINDUP
				phaseEndsAt = now + 18L
				lockedDir = horizontalDir(target.position().subtract(mob.position()))
				mob.navigation.stop()
				MobActionBroadcaster.playAction(level, mob, MobAction.RAVAGER_CHARGE_PAW, 20, isCmd)
				level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.RAVAGER_ROAR, mob.soundSource, 1.1f, 0.95f)
			} else if (phase == Phase.WINDUP) {
				mob.lookControl.setLookAt(target, 35f, 35f)
				if (now % 3L == 0L) {
					level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, mob.x, mob.y + 0.2, mob.z, 3, 0.4, 0.1, 0.4, 0.02)
				}
				if (now >= phaseEndsAt) {
					lockedDir = horizontalDir(target.position().subtract(mob.position()))
					phase = Phase.EXECUTE
					phaseEndsAt = now + 22L
				}
			} else if (phase == Phase.EXECUTE) {
				mob.deltaMovement = Vec3(lockedDir.x * 0.72, mob.deltaMovement.y, lockedDir.z * 0.72)
				if (mob.horizontalCollision) {
					// 猛撞实心墙！自我晕眩 2 秒（40 tick）并播放晕头转向动画！
					wallStunUntil = now + 40L
					specialCooldownUntil = now + 180L
					phase = Phase.IDLE
					mob.navigation.stop()
					MobActionBroadcaster.playAction(level, mob, MobAction.RAVAGER_WALL_STUN, 40, isCmd)
					level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.ANVIL_LAND, mob.soundSource, 0.85f, 0.7f)
					level.sendParticles(ParticleTypes.EXPLOSION, mob.x, mob.y + 1.2, mob.z, 2, 0.4, 0.4, 0.4, 0.0)
					return
				}
				if (mob.distanceToSqr(target) <= 7.5) {
					mob.doHurtTarget(level, target)
					target.knockback(1.0, mob.x - target.x, mob.z - target.z, level.damageSources().mobAttack(mob), 6.0f)
					specialCooldownUntil = now + 160L
					phase = Phase.IDLE
					return
				}
				if (now >= phaseEndsAt) {
					specialCooldownUntil = now + 140L
					phase = Phase.IDLE
				}
			}
			return
		}

		// 7d. 苦力怕猫腰盲区潜行 + 围城气浪（默认绝不炸玩家建筑）
		if (mob is Creeper) {
			val look = target.lookAngle
			val playerLooking = AllianceTaskAllocator.isLookingAt(look.x, look.z, target.x, target.z, mob.x, mob.z, 0.65)
			val playerBackTurned = !AllianceTaskAllocator.isLookingAt(look.x, look.z, target.x, target.z, mob.x, mob.z, 0.1)

			if (now >= repathAt) {
				repathAt = now + 10L
				val path = mob.navigation.createPath(target, 0)
				val blockedClose = (path == null || !path.canReach()) && mob.distanceToSqr(target) <= 30.0
				if (blockedClose) {
					siegeBlockedTicks += 10
					if (siegeBlockedTicks >= 60 && now >= specialCooldownUntil) {
						siegeBlockedTicks = 0
						specialCooldownUntil = now + 140L
						if (UltraHardConfigs.values.creeperSiegeBreachBlocks) {
							AllianceManager.emitSignal(level, mob, SignalType.CREEPER_ARMED, mob.position(), 35L)
							mob.ignite()
						} else {
							// 方案 A 默认：不炸毁玩家建筑，释放高压震荡气浪震退并减速门后玩家！
							level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.WIND_CHARGE_BURST.value(), mob.soundSource, 1.0f, 0.75f)
							level.sendParticles(ParticleTypes.GUST_EMITTER_SMALL, mob.x, mob.y + 1.0, mob.z, 2, 0.3, 0.3, 0.3, 0.05)
							target.knockback(0.85, mob.x - target.x, mob.z - target.z, level.damageSources().mobAttack(mob), 2.0f)
							target.addEffect(MobEffectInstance(MobEffects.SLOWNESS, 60, 1, false, true, true))
						}
						return
					}
				} else {
					siegeBlockedTicks = 0
				}

				if (playerBackTurned) {
					MobActionBroadcaster.playAction(level, mob, MobAction.CREEPER_STALK_LEAN, 24, isCmd)
					mob.navigation.moveTo(target, 1.24)
				} else if (playerLooking && mob.distanceToSqr(target) > 25.0) {
					val toTarget = horizontalDir(target.position().subtract(mob.position()))
					val side = Vec3(-toTarget.z, 0.0, toTarget.x).scale(if (mob.id % 2 == 0) 3.0 else -3.0)
					val flank = target.position().add(side)
					mob.navigation.moveTo(flank.x, flank.y, flank.z, 1.05)
				} else {
					mob.navigation.moveTo(target, 1.05)
				}
			}
		}
	}

	private fun tickZombieBoostPair(
		level: ServerLevel,
		alliance: AllianceManager.MobAlliance,
		task: AssignedTask,
		target: ServerPlayer,
		now: Long,
		isCmd: Boolean,
	) {
		val partner = task.focusEntityId?.let { alliance.members[it]?.get() }?.takeIf { it.isAlive } ?: run {
			phase = Phase.IDLE
			return
		}
		mob.lookControl.setLookAt(target, 30f, 30f)

		if (task.subRole == TaskSubRole.BOOST_BASE) {
			if (phase == Phase.IDLE) {
				phase = Phase.WINDUP
				phaseEndsAt = now + 20L
				mob.navigation.stop()
				MobActionBroadcaster.playAction(level, mob, MobAction.BOOST_CROUCH, 22, isCmd)
			} else if (now >= phaseEndsAt) {
				specialCooldownUntil = now + 80L
				phase = Phase.IDLE
			}
			return
		}

		// BOOST_JUMPER：靠近底座僵尸，蓄力 10 tick 后被真实物理托举跃上 2 格高台！
		if (phase == Phase.IDLE) {
			if (mob.distanceToSqr(partner) > 4.5) {
				if (now >= repathAt) {
					repathAt = now + 8L
					mob.navigation.moveTo(partner, 1.2)
				}
				return
			}
			phase = Phase.WINDUP
			phaseEndsAt = now + 10L
			mob.navigation.stop()
			MobActionBroadcaster.playAction(level, partner, MobAction.BOOST_CROUCH, 18, partner.uuid == alliance.commanderId)
		} else if (phase == Phase.WINDUP && now >= phaseEndsAt) {
			// 安全校验：确保头顶 2 格净空，绝不卡墙或瞬移
			val aboveHead = mob.blockPosition().above(2)
			if (mob.onGround() && level.isLoaded(aboveHead) && level.getBlockState(aboveHead).isAir) {
				val toTarget = horizontalDir(target.position().subtract(mob.position()))
				mob.deltaMovement = Vec3(toTarget.x * 0.34, 0.64, toTarget.z * 0.34)
				MobActionBroadcaster.playAction(level, mob, MobAction.BOOST_VAULT, 16, isCmd)
				level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.ZOMBIE_AMBIENT, mob.soundSource, 0.8f, 1.3f)
				level.sendParticles(ParticleTypes.CLOUD, mob.x, mob.y + 0.2, mob.z, 6, 0.25, 0.1, 0.25, 0.04)
			}
			specialCooldownUntil = now + 90L
			phase = Phase.IDLE
		}
	}

	// ── 8. 侧后包抄与蜘蛛伏击吐丝 / 末影人残影影步（FLANK_AMBUSHER） ──
	private fun shouldRunFlanker(level: ServerLevel, target: ServerPlayer, now: Long): Boolean {
		if (mob is EnderMan) {
			return phase != Phase.IDLE || (now >= specialCooldownUntil && shouldEndermanBlink(target))
		}
		if (mob is Spider) {
			if (phase != Phase.IDLE) return true
			val d = mob.distanceToSqr(target)
			if (d in 16.0..110.0 && now >= specialCooldownUntil && mob.sensing.hasLineOfSight(target)) return true
			if (mob is CaveSpider && target.hasEffect(MobEffects.POISON) && d < 12.25) return true
		}
		// 近战侧翼包抄只在距玩家 > 2.8 格时导航，贴脸立刻交给原版近战！
		return mob.distanceToSqr(target) > 8.0
	}

	private fun tickFlanker(
		level: ServerLevel,
		target: ServerPlayer,
		task: AssignedTask,
		now: Long,
		isCmd: Boolean,
	) {
		// 8a. 末影人 0.45 秒紫雾残影预警影步
		if (mob is EnderMan) {
			tickEndermanBlink(level, target, now, isCmd)
			return
		}

		// 8b. 蜘蛛伏击扑咬 + 4 秒临时吐丝弹 + 洞穴蜘蛛毒后游击
		if (mob is Spider) {
			mob.lookControl.setLookAt(target, 35f, 35f)
			val distSq = mob.distanceToSqr(target)

			if (phase == Phase.WINDUP) {
				mob.navigation.stop()
				if (now >= phaseEndsAt) {
					val dir = horizontalDir(target.position().subtract(mob.position()))
					if (lockedPoint != null) {
						WebProjectileManager.launch(level, mob, target.position().add(0.0, 0.4, 0.0))
						specialCooldownUntil = now + 180L
					} else if (mob.onGround()) {
						mob.jumpFromGround()
						mob.deltaMovement = Vec3(dir.x * 0.68, maxOf(mob.deltaMovement.y, 0.44), dir.z * 0.68)
						specialCooldownUntil = now + 90L
					}
					lockedPoint = null
					phase = Phase.IDLE
				}
				return
			}

			// 洞穴蜘蛛上毒后短暂后跳拉扯等待毒素跳血
			if (mob is CaveSpider && target.hasEffect(MobEffects.POISON) && distSq < 12.25) {
				if (now >= repathAt) {
					repathAt = now + 12L
					val away = horizontalDir(mob.position().subtract(target.position()))
					val back = mob.position().add(away.scale(5.0))
					mob.navigation.moveTo(back.x, back.y, back.z, 1.25)
				}
				return
			}

			// 中远距离（5～10.5 格）：扬前腿吐出白雾蛛丝弹！
			if (UltraHardConfigs.values.spiderWebSpitEnabled && distSq in 25.0..110.0 && now >= specialCooldownUntil && mob.sensing.hasLineOfSight(target)) {
				phase = Phase.WINDUP
				phaseEndsAt = now + 10L
				lockedPoint = target.position()
				mob.navigation.stop()
				MobActionBroadcaster.playAction(level, mob, MobAction.SPIDER_WEB_SPIT, 14, isCmd)
				level.sendParticles(ParticleTypes.WHITE_SMOKE, mob.x, mob.eyeY, mob.z, 5, 0.2, 0.15, 0.2, 0.02)
				return
			}

			// 中近距离（4～8 格）：压低八腿蓄力飞扑！
			if (mob.onGround() && distSq in 16.0..64.0 && now >= specialCooldownUntil && mob.sensing.hasLineOfSight(target)) {
				phase = Phase.WINDUP
				phaseEndsAt = now + 9L
				lockedPoint = null
				mob.navigation.stop()
				MobActionBroadcaster.playAction(level, mob, MobAction.SPIDER_POUNCE_CROUCH, 12, isCmd)
				level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.SPIDER_AMBIENT, mob.soundSource, 0.9f, 1.35f)
				return
			}
		}

		// 8c. 通用左右侧翼包抄（按指挥官颁发的 FLANK_LEFT / FLANK_RIGHT 通道切入，不扎堆正面）
		if (now >= repathAt) {
			repathAt = now + 10L
			val facing = horizontalDir(target.lookAngle)
			val left = Vec3(-facing.z, 0.0, facing.x)
			val sideSign = if (task.subRole == TaskSubRole.FLANK_RIGHT) -1.0 else 1.0
			val flankPoint = target.position().subtract(facing.scale(1.6)).add(left.scale(sideSign * 2.6))
			val path = mob.navigation.createPath(BlockPos.containing(flankPoint), 0)
			if (path != null && path.canReach()) {
				mob.navigation.moveTo(path, 1.22)
			} else {
				mob.navigation.moveTo(target, 1.18)
			}
		}
	}

	private fun shouldEndermanBlink(target: ServerPlayer): Boolean {
		val look = target.lookAngle
		val facingMe = AllianceTaskAllocator.isLookingAt(look.x, look.z, target.x, target.z, mob.x, mob.z, 0.58)
		val aimingBow = target.isUsingItem && (target.useItem.`is`(Items.BOW) || target.useItem.`is`(Items.CROSSBOW))
		return facingMe || target.isBlocking || aimingBow
	}

	private fun tryStartEndermanBlink(level: ServerLevel, target: ServerPlayer, now: Long, isCmd: Boolean) {
		val facing = horizontalDir(target.lookAngle)
		val left = Vec3(-facing.z, 0.0, facing.x)
		val side = if (mob.id % 2 == 0) 1.0 else -1.0
		val candidates = listOf(
			target.position().subtract(facing.scale(3.0)).add(left.scale(side * 1.2)),
			target.position().subtract(facing.scale(3.0)).add(left.scale(-side * 1.2)),
			target.position().add(left.scale(side * 3.2)),
		)
		for (c in candidates) {
			val safe = findSafeEndermanBlock(level, mob, c) ?: continue
			lockedPoint = Vec3(safe.x + 0.5, safe.y.toDouble(), safe.z + 0.5)
			phase = Phase.WINDUP
			phaseEndsAt = now + 9L
			level.sendParticles(ParticleTypes.PORTAL, safe.x + 0.5, safe.y + 1.0, safe.z + 0.5, 14, 0.3, 0.7, 0.3, 0.05)
			MobActionBroadcaster.playAction(level, mob, MobAction.SALUTE_ACKNOWLEDGE, 10, isCmd)
			return
		}
	}

	private fun tickEndermanBlink(level: ServerLevel, target: ServerPlayer, now: Long, isCmd: Boolean) {
		if (phase == Phase.IDLE) {
			tryStartEndermanBlink(level, target, now, isCmd)
			return
		}
		val dest = lockedPoint ?: run { phase = Phase.IDLE; return }
		level.sendParticles(ParticleTypes.REVERSE_PORTAL, dest.x, dest.y + 1.0, dest.z, 4, 0.25, 0.6, 0.25, 0.02)
		if (now >= phaseEndsAt) {
			phase = Phase.IDLE
			lockedPoint = null
			val safe = findSafeEndermanBlock(level, mob, dest)
			if (safe != null) {
				mob.teleportTo(level, safe.x + 0.5, safe.y.toDouble(), safe.z + 0.5, emptySet(), mob.yRot, mob.xRot, false)
				level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.ENDERMAN_TELEPORT, mob.soundSource, 0.9f, 1.15f)
				specialCooldownUntil = now + 90L
			}
		}
	}

	// ── 9. 正面牵制（VANGUARD_PIN：让射界 / 僵尸扑抓 / 凋灵暗影突刺） ──
	private fun shouldRunVanguard(
		level: ServerLevel,
		alliance: AllianceManager.MobAlliance,
		target: ServerPlayer,
		now: Long,
	): Boolean {
		if (phase != Phase.IDLE) return true
		// 收到骷髅 LINE_OF_FIRE 信号且自己正挡在射线上 -> 立刻侧跨 1.5 格让出射界！
		val lineSignal = alliance.signals.firstOrNull { it.type == SignalType.LINE_OF_FIRE && now <= it.expiresAtTick }
		if (lineSignal != null) {
			val shooter = alliance.members[lineSignal.senderId]?.get()
			if (shooter != null && AllianceTaskAllocator.isLineOfFireBlockedByAlly(
					shooter.x, shooter.eyeY, shooter.z,
					target.x, target.eyeY, target.z,
					mob.x, mob.y + mob.bbHeight * 0.5, mob.z,
				)
			) return true
		}
		// 凋灵剑士暗影突刺 / 僵尸半血或中距离狂暴扑抓
		val d = mob.distanceToSqr(target)
		if (mob is WitherSkeleton && !isBowWielding(mob) && d in 14.0..49.0 && now >= specialCooldownUntil && mob.sensing.hasLineOfSight(target)) {
			return true
		}
		if (mob is Zombie && d in 9.0..28.0 && now >= specialCooldownUntil && mob.sensing.hasLineOfSight(target) && mob.onGround()) {
			return true
		}
		return false
	}

	private fun tickVanguard(
		level: ServerLevel,
		alliance: AllianceManager.MobAlliance,
		target: ServerPlayer,
		now: Long,
		isCmd: Boolean,
	) {
		// 优先响应骷髅 LINE_OF_FIRE：侧跨 1.6 格给狙击手清出完美射界！
		val lineSignal = alliance.signals.firstOrNull { it.type == SignalType.LINE_OF_FIRE && now <= it.expiresAtTick }
		if (phase == Phase.IDLE && lineSignal != null) {
			val shooter = alliance.members[lineSignal.senderId]?.get()
			if (shooter != null) {
				val dir = horizontalDir(target.position().subtract(shooter.position()))
				val side = Vec3(-dir.z, 0.0, dir.x).scale(if (mob.id % 2 == 0) 1.8 else -1.8)
				val stepPos = mob.position().add(side)
				mob.navigation.moveTo(stepPos.x, stepPos.y, stepPos.z, 1.25)
				MobActionBroadcaster.playAction(level, mob, MobAction.SALUTE_ACKNOWLEDGE, 10, isCmd)
				return
			}
		}

		// 凋灵剑士暗影突刺 & 僵尸狂暴扑抓
		mob.lookControl.setLookAt(target, 35f, 35f)
		if (phase == Phase.IDLE) {
			phase = Phase.WINDUP
			val windup = if (mob is WitherSkeleton) 10L else 6L
			phaseEndsAt = now + windup
			mob.navigation.stop()
			val action = if (mob is WitherSkeleton) MobAction.HEAVY_CLEAVE_WINDUP else MobAction.RALLY_HOWL
			MobActionBroadcaster.playAction(level, mob, action, (windup + 6).toInt(), isCmd)
			val particle = if (mob is WitherSkeleton) ParticleTypes.LARGE_SMOKE else ParticleTypes.CRIT
			level.sendParticles(particle, mob.x, mob.y + 1.1, mob.z, 6, 0.25, 0.25, 0.25, 0.04)
		} else if (now >= phaseEndsAt) {
			val dir = horizontalDir(target.position().subtract(mob.position()))
			val burst = if (mob is WitherSkeleton) 0.72 else 0.54
			mob.deltaMovement = Vec3(dir.x * burst, maxOf(mob.deltaMovement.y, 0.20), dir.z * burst)
			specialCooldownUntil = now + (if (mob is WitherSkeleton) 110L else 100L)
			phase = Phase.IDLE
		}
	}

	// ── 辅助工具 ──
	private fun throwPotionAt(level: ServerLevel, witch: Witch, target: LivingEntity, potion: net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion>) {
		val dx = target.x + target.deltaMovement.x - witch.x
		val dy = target.eyeY - 1.1 - witch.y
		val dz = target.z + target.deltaMovement.z - witch.z
		val horiz = sqrt(dx * dx + dz * dz)
		val stack = PotionContents.createItemStack(Items.SPLASH_POTION, potion)
		Projectile.spawnProjectileUsingShoot(::ThrownSplashPotion, level, stack, witch, dx, dy + horiz * 0.2, dz, 0.75f, 4.0f)
		level.playSound(null, witch.x, witch.y, witch.z, SoundEvents.WITCH_THROW, witch.soundSource, 1.0f, 1.1f)
	}

	private fun spawnBlightCloud(level: ServerLevel, witch: Witch, pos: Vec3) {
		val cloud = AreaEffectCloud(level, pos.x, pos.y + 0.1, pos.z)
		cloud.setOwner(witch)
		cloud.radius = 2.5f
		cloud.radiusPerTick = -0.015f
		cloud.duration = 60
		cloud.waitTime = 5
		cloud.addEffect(MobEffectInstance(MobEffects.SLOWNESS, 50, 0))
		cloud.addEffect(MobEffectInstance(MobEffects.WEAKNESS, 50, 0))
		level.addFreshEntity(cloud)
		level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.SPLASH_POTION_BREAK, witch.soundSource, 0.9f, 0.85f)
	}

	private fun spawnDefensiveFangRing(level: ServerLevel, evoker: Evoker) {
		val count = 6
		for (i in 0 until count) {
			val angle = i * (Math.PI * 2.0 / count)
			val fx = evoker.x + cos(angle) * 2.2
			val fz = evoker.z + sin(angle) * 2.2
			level.addFreshEntity(EvokerFangs(level, fx, evoker.y, fz, angle.toFloat(), i * 2, evoker))
		}
		level.playSound(null, evoker.x, evoker.y, evoker.z, SoundEvents.EVOKER_PREPARE_ATTACK, evoker.soundSource, 0.9f, 1.0f)
	}

	private fun findSafeEndermanBlock(level: ServerLevel, mob: Mob, dest: Vec3): BlockPos? {
		val base = BlockPos.containing(dest.x, dest.y, dest.z)
		for (dy in listOf(0, 1, -1)) {
			val p = base.offset(0, dy, 0)
			if (!level.isLoaded(p)) continue
			if (!level.getBlockState(p).isAir || !level.getBlockState(p.above()).isAir || !level.getBlockState(p.above(2)).isAir) continue
			if (!level.getFluidState(p).isEmpty || !level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)) continue
			val offset = Vec3.atBottomCenterOf(p).subtract(mob.position())
			if (level.noCollision(mob, mob.boundingBox.move(offset))) return p
		}
		return null
	}

	private fun isBowWielding(mob: Mob): Boolean =
		mob.mainHandItem.`is`(Items.BOW) || mob.offhandItem.`is`(Items.BOW)

	private fun horizontalDir(vec: Vec3): Vec3 {
		val h = Vec3(vec.x, 0.0, vec.z)
		return if (h.lengthSqr() < 1e-4) Vec3(1.0, 0.0, 0.0) else h.normalize()
	}
}
