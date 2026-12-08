package com.nanagokyuu.ultrahard.ai.alliance

import com.nanagokyuu.ultrahard.animation.MobAction
import com.nanagokyuu.ultrahard.animation.MobActionBroadcaster
import com.nanagokyuu.ultrahard.bloodmoon.BloodMoon
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import com.nanagokyuu.ultrahard.elite.EliteMob
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicInteger
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.boss.enderdragon.EnderDragon
import net.minecraft.world.entity.boss.wither.WitherBoss
import net.minecraft.world.entity.monster.Blaze
import net.minecraft.world.entity.monster.Creeper
import net.minecraft.world.entity.monster.EnderMan
import net.minecraft.world.entity.monster.Endermite
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.entity.monster.Phantom
import net.minecraft.world.entity.monster.Ravager
import net.minecraft.world.entity.monster.Shulker
import net.minecraft.world.entity.monster.Silverfish
import net.minecraft.world.entity.monster.Witch
import net.minecraft.world.entity.monster.illager.Evoker
import net.minecraft.world.entity.monster.illager.Pillager
import net.minecraft.world.entity.monster.illager.Vindicator
import net.minecraft.world.entity.monster.piglin.Piglin
import net.minecraft.world.entity.monster.piglin.PiglinBrute
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton
import net.minecraft.world.entity.monster.spider.CaveSpider
import net.minecraft.world.entity.monster.spider.Spider
import net.minecraft.world.entity.monster.warden.Warden
import net.minecraft.world.entity.monster.zombie.Zombie
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3

/**
 * 怪物联盟调度中心：
 * - 自主按阵营亲和度结盟、合并、推举小队指挥官；
 * - 严格守住中立生物边界（绝不主动激怒末影人、僵尸猪灵、穿金甲猪灵、白天蜘蛛、监守者）；
 * - 驱动战地信号广播、每 20 tick（或紧急信号瞬间）重新分配唯一任务卡、斩首 4 秒混乱与副官继任；
 * - 提供同盟反内斗 + 80% 友伤减免（保留孤立骷髅射苦力怕刷唱片）；
 * - 支持 /ultrahard alliance debug 实时头顶战术看板。
 */
object AllianceManager {
	private const val DEBUG_TAG = "ultrahard_alliance_debug_name"

	class MobAlliance(
		val serial: Int,
		val faction: AllianceFaction,
		val level: ServerLevel,
	) {
		val members = LinkedHashMap<UUID, WeakReference<Mob>>()
		val tasks = HashMap<UUID, AssignedTask>()
		val signals = ArrayList<ActiveSignal>()
		val signalCooldowns = HashMap<SignalType, Long>()
		val threatByPlayer = HashMap<UUID, Double>()
		var commanderId: UUID? = null
		var sharedTarget: WeakReference<ServerPlayer>? = null
		var disruptedUntil: Long = Long.MIN_VALUE
		var lastHuddleTick: Long = Long.MIN_VALUE
		var lastOrderGestureTick: Long = Long.MIN_VALUE
		var dirtyReallocate: Boolean = false

		fun liveMembers(): List<Mob> {
			val list = ArrayList<Mob>(members.size)
			val iter = members.entries.iterator()
			while (iter.hasNext()) {
				val mob = iter.next().value.get()
				if (mob == null || !mob.isAlive || mob.isRemoved || mob.level() !== level) {
					iter.remove()
					continue
				}
				list.add(mob)
			}
			return list
		}

		fun commander(): Mob? = commanderId?.let { members[it]?.get() }?.takeIf { it.isAlive && !it.isRemoved }
	}

	private val idCounter = AtomicInteger(1)
	private val alliancesByLevel = WeakHashMap<ServerLevel, MutableList<MobAlliance>>()
	private val memberToAlliance = WeakHashMap<Mob, MobAlliance>()
	private val trackedHostiles = WeakHashMap<ServerLevel, MutableSet<Mob>>()

	@Volatile
	var debugOverlayEnabled: Boolean = false
		private set

	fun register() {
		ServerEntityEvents.ENTITY_LOAD.register { entity, level ->
			if (entity is Mob && isEligibleHostileType(entity)) {
				trackedHostiles.getOrPut(level) { Collections.newSetFromMap(WeakHashMap()) }.add(entity)
			}
		}
		ServerEntityEvents.ENTITY_UNLOAD.register { entity, level ->
			if (entity is Mob) {
				trackedHostiles[level]?.remove(entity)
				removeMember(entity, killed = false)
			}
		}
		ServerLivingEntityEvents.AFTER_DEATH.register { entity, _ ->
			if (entity is Mob) {
				removeMember(entity, killed = true)
			}
		}
		ServerTickEvents.END_SERVER_TICK.register { server ->
			for (level in server.allLevels) {
				if (!UltraHardDifficulties.isUltraHard(level)) continue
				tickLevel(level)
			}
		}
	}

	fun toggleDebugOverlay(server: net.minecraft.server.MinecraftServer): Boolean {
		debugOverlayEnabled = !debugOverlayEnabled
		if (!debugOverlayEnabled) {
			for (level in server.allLevels) {
				for (alliance in alliancesByLevel[level].orEmpty()) {
					for (mob in alliance.liveMembers()) {
						clearDebugName(mob)
					}
				}
			}
		}
		return debugOverlayEnabled
	}

	fun summary(level: ServerLevel): Pair<Int, Int> {
		val list = alliancesByLevel[level].orEmpty()
		val count = list.size
		val members = list.sumOf { it.liveMembers().size }
		return count to members
	}

	fun allianceOf(mob: Mob): MobAlliance? = memberToAlliance[mob]

	fun isCommander(mob: Mob): Boolean = memberToAlliance[mob]?.commanderId == mob.uuid

	fun taskOf(mob: Mob): AssignedTask? = memberToAlliance[mob]?.tasks?.get(mob.uuid)

	fun areAllies(a: Entity?, b: Entity?): Boolean {
		val mobA = a as? Mob ?: return false
		val mobB = b as? Mob ?: return false
		if (mobA === mobB) return false
		val alA = memberToAlliance[mobA] ?: return false
		return alA === memberToAlliance[mobB]
	}

	/**
	 * 同盟反内斗判定：
	 * 1. 同属一个联盟的成员绝对禁止互相锁定仇恨；
	 * 2. 附近有玩家时，常规敌对生物之间不因误伤转移仇恨；
	 * 3. 苦力怕本身不反击，且单独存在的骷髅射死苦力怕仍保留原版唱片掉落机制。
	 */
	@JvmStatic
	fun shouldIgnoreAlliedRetaliation(mob: Mob, proposedTarget: LivingEntity): Boolean {
		val level = mob.level() as? ServerLevel ?: return false
		if (!UltraHardDifficulties.isUltraHard(level)) return false
		if (proposedTarget === mob || proposedTarget !is Mob) return false
		if (areAllies(mob, proposedTarget)) return true
		if ((mob is Enemy || mob is Monster) && (proposedTarget is Enemy || proposedTarget is Monster)) {
			val r = UltraHardConfigs.values.hostileRetaliationSuppressionRadius
			return level.getEntities(mob, mob.boundingBox.inflate(r)) {
				it is ServerPlayer && it.isAlive && !it.isSpectator
			}.isNotEmpty()
		}
		return false
	}

	/** 供无损伤害管线调用：同盟内部友伤减免（默认 80% 减伤 = 乘以 0.2f）。 */
	fun friendlyFireMultiplier(attacker: Entity?, victim: LivingEntity): Float {
		if (!areAllies(attacker, victim)) return 1.0f
		return UltraHardConfigs.values.allianceFriendlyFireMultiplier.coerceIn(0.0f, 1.0f)
	}

	/** 记录玩家对联盟成员的伤害，驱动全盟共享仇恨与残血求救（DISTRESS）。 */
	fun onMemberDamagedByPlayer(mob: Mob, attacker: ServerPlayer, damage: Float) {
		val level = mob.level() as? ServerLevel ?: return
		if (!UltraHardDifficulties.isUltraHard(level)) return
		val alliance = memberToAlliance[mob] ?: return
		alliance.threatByPlayer[attacker.uuid] = ((alliance.threatByPlayer[attacker.uuid] ?: 0.0) + damage * 2.0).coerceAtMost(80.0)
		shareTarget(alliance, attacker, mob)

		// 脆皮核心、指挥官或任意成员血量跌破 45% 时向组织发出 DISTRESS 求援信号！
		val hpRatio = if (mob.maxHealth > 0f) mob.health / mob.maxHealth else 1f
		val archetype = classifyArchetype(mob)
		val isCore = mob.uuid == alliance.commanderId || archetype.isRanged || archetype.isSupport
		if (hpRatio <= 0.45f || (isCore && mob.distanceToSqr(attacker) <= 20.0)) {
			emitSignal(level, mob, SignalType.DISTRESS, mob.position(), 80L)
		}
	}

	/** 向所属联盟广播一条战地信号，驱动粒子弧线、肢体动作与立即重分配任务。 */
	fun emitSignal(level: ServerLevel, sender: Mob, type: SignalType, pos: Vec3, durationTicks: Long) {
		val alliance = memberToAlliance[sender] ?: return
		val now = level.gameTime
		val cooldown = when (type) {
			SignalType.CREEPER_ARMED -> 20L
			SignalType.LINE_OF_FIRE -> 30L
			SignalType.DISTRESS -> 50L
			SignalType.PLAYER_HEALING -> 50L
			else -> 40L
		}
		val lastAt = alliance.signalCooldowns[type] ?: Long.MIN_VALUE
		if (now - lastAt < cooldown) return
		alliance.signalCooldowns[type] = now

		alliance.signals.removeIf { it.type == type && it.senderId == sender.uuid }
		alliance.signals.add(ActiveSignal(type, sender.uuid, pos.x, pos.y, pos.z, now + durationTicks))
		alliance.dirtyReallocate = true

		val live = alliance.liveMembers()
		AllianceSignalBus.expressSignal(level, sender, live, type, sender.uuid == alliance.commanderId)
	}

	private fun tickLevel(level: ServerLevel) {
		val now = level.gameTime
		val alliances = alliancesByLevel.getOrPut(level) { ArrayList() }

		// 1. 每 20 tick 进行一次自主结盟与小联盟合并
		if (now % 20L == 0L) {
			formAndMergeAlliances(level, alliances)
		}

		// 2. 更新每个活跃联盟的信号、目标、指挥官与任务分配
		val iter = alliances.iterator()
		while (iter.hasNext()) {
			val alliance = iter.next()
			val live = alliance.liveMembers()
			if (live.size < 2) {
				// 仅剩 0～1 人时解散联盟，还原调试名并清除指挥官星火
				for (lone in live) {
					memberToAlliance.remove(lone)
					clearDebugName(lone)
					MobActionBroadcaster.syncCommanderFlag(level, lone, false)
				}
				iter.remove()
				continue
			}

			val tickOffset = Math.floorMod(alliance.serial.toLong(), 10L)
			val scheduledTick = now % 10L == tickOffset
			if (!scheduledTick && !alliance.dirtyReallocate) continue

			tickAlliance(level, alliance, live, now)
		}
	}

	private fun tickAlliance(level: ServerLevel, alliance: MobAlliance, live: List<Mob>, now: Long) {
		alliance.signals.removeIf { now > it.expiresAtTick }
		alliance.dirtyReallocate = false

		// 2a. 确保有合法指挥官
		var commander = alliance.commander()
		if (commander == null) {
			val snapshots = live.map { toSnapshot(it, alliance, null) }
			val newId = AllianceTaskAllocator.electCommander(snapshots)
			alliance.commanderId = newId
			commander = alliance.commander()
			if (commander != null) {
				MobActionBroadcaster.syncCommanderFlag(level, commander, true)
			}
		} else if (now % 20L == Math.floorMod(alliance.serial.toLong(), 20L)) {
			AllianceSignalBus.emitCommanderMarker(level, commander)
		}

		// 2b. 同步全盟共享目标（视野共享 + 仇恨汇集）
		val target = resolveSharedTarget(level, alliance, live, now)

		// 2c. 检测战场实时事件并自动发信号（回血警报、举盾/高台、苦力怕膨胀、残血求救）
		if (target != null) {
			senseCombatSignals(level, alliance, live, target)
		} else if (now - alliance.lastHuddleTick >= 160L && live.size >= 2) {
			// 脱战巡逻交头接耳动作！
			val first = commander ?: live[0]
			val partner = live.firstOrNull { it !== first && it.distanceToSqr(first) <= 16.0 }
			if (partner != null) {
				alliance.lastHuddleTick = now
				AllianceSignalBus.expressHuddle(level, first, partner, first.uuid == alliance.commanderId, partner.uuid == alliance.commanderId)
			}
		}

		// 2d. 运行纯函数效用分配器为每只怪物颁发唯一任务卡
		val targetSit = target?.let {
			val snared = it.hasEffect(MobEffects.SLOWNESS) || level.getBlockState(it.blockPosition()).`is`(Blocks.COBWEB)
			TargetSituation(
				x = it.x,
				y = it.y,
				z = it.z,
				isBlocking = it.isBlocking,
				isHealing = isPlayerHealing(it),
				isSnared = snared,
			)
		}
		val disrupted = now < alliance.disruptedUntil
		val snapshots = live.map { toSnapshot(it, alliance, target) }
		val newTasks = AllianceTaskAllocator.allocateTasks(
			members = snapshots,
			commanderId = alliance.commanderId,
			target = targetSit,
			signals = alliance.signals,
			nowTick = now,
			disrupted = disrupted,
			pillarBoostEnabled = UltraHardConfigs.values.zombiePillarBoostEnabled,
		)

		// 2e. 写入任务卡；当发生显著换岗时播放「指挥官抬手指点 -> 队友点头领命」交互动作！
		var gesturedThisCycle = false
		for (mob in live) {
			val oldTask = alliance.tasks[mob.uuid]
			val newTask = newTasks[mob.uuid] ?: continue
			alliance.tasks[mob.uuid] = newTask
			if (oldTask?.role != newTask.role && !disrupted) {
				if (newTask.role == TaskRole.EVADE_BLAST) {
					MobActionBroadcaster.playAction(level, mob, MobAction.EVADE_DUCK, isCommander = mob.uuid == alliance.commanderId)
				} else if (newTask.role == TaskRole.BODYGUARD) {
					MobActionBroadcaster.playAction(level, mob, MobAction.BODYGUARD_BRACE, isCommander = mob.uuid == alliance.commanderId)
				} else if (!gesturedThisCycle && now - alliance.lastOrderGestureTick >= 35L && target != null) {
					gesturedThisCycle = true
					alliance.lastOrderGestureTick = now
					AllianceSignalBus.expressOrderIssued(level, commander, mob, mob.uuid == alliance.commanderId, newTask.urgent)
				}
			}
			if (debugOverlayEnabled) {
				updateDebugName(mob, alliance, newTask)
			}
		}
	}

	private fun senseCombatSignals(level: ServerLevel, alliance: MobAlliance, live: List<Mob>, target: ServerPlayer) {
		val healing = isPlayerHealing(target)
		val blocking = target.isBlocking
		for (mob in live) {
			if (mob is Creeper && mob.swellDir > 0) {
				emitSignal(level, mob, SignalType.CREEPER_ARMED, mob.position(), 35L)
			}
			if (healing && mob.distanceToSqr(target) <= 400.0 && mob.sensing.hasLineOfSight(target)) {
				emitSignal(level, mob, SignalType.PLAYER_HEALING, target.position(), 55L)
			}
			if (blocking && mob.distanceToSqr(target) <= 64.0 && mob.sensing.hasLineOfSight(target)) {
				emitSignal(level, mob, SignalType.TARGET_FORTIFIED, target.position(), 50L)
			}
		}
	}

	private fun resolveSharedTarget(
		level: ServerLevel,
		alliance: MobAlliance,
		live: List<Mob>,
		now: Long,
	): ServerPlayer? {
		// 衰减仇恨表
		alliance.threatByPlayer.entries.removeIf { (uuid, score) ->
			val p = level.server.playerList.getPlayer(uuid)
			p == null || !p.isAlive || p.isCreative || p.isSpectator || p.level() !== level || score <= 0.5
		}
		alliance.threatByPlayer.replaceAll { _, v -> (v - 0.5).coerceAtLeast(0.0) }

		// 任意成员发现合法生存/冒险玩家 -> 共享视野并广播 CONTACT
		for (mob in live) {
			val mobTarget = mob.target as? ServerPlayer ?: continue
			if (!mobTarget.isAlive || mobTarget.isCreative || mobTarget.isSpectator || mobTarget.level() !== level) continue
			if (alliance.sharedTarget?.get() !== mobTarget) {
				shareTarget(alliance, mobTarget, mob)
			}
		}

		var chosen = alliance.sharedTarget?.get()?.takeIf {
			it.isAlive && !it.isCreative && !it.isSpectator && it.level() === level &&
				live.any { m -> m.distanceToSqr(it) <= 36.0 * 36.0 }
		}

		// 若多人联机中有更高仇恨玩家在范围内，平滑转火
		if (alliance.threatByPlayer.isNotEmpty()) {
			val topId = alliance.threatByPlayer.maxByOrNull { it.value }?.key
			val topPlayer = topId?.let { level.server.playerList.getPlayer(it) }?.takeIf {
				it.isAlive && !it.isCreative && !it.isSpectator && it.level() === level &&
					live.any { m -> m.distanceToSqr(it) <= 32.0 * 32.0 }
			}
			if (topPlayer != null) chosen = topPlayer
		}

		alliance.sharedTarget = chosen?.let { WeakReference(it) }
		if (chosen != null) {
			for (mob in live) {
				if (mob.target !== chosen && canAcceptSharedTarget(mob, chosen)) {
					mob.target = chosen
				}
			}
		}
		return chosen
	}

	private fun shareTarget(alliance: MobAlliance, player: ServerPlayer, spotter: Mob) {
		val wasNull = alliance.sharedTarget?.get() == null
		alliance.sharedTarget = WeakReference(player)
		if (wasNull) {
			emitSignal(alliance.level, spotter, SignalType.CONTACT, player.position(), 60L)
		}
	}

	private fun formAndMergeAlliances(level: ServerLevel, alliances: MutableList<MobAlliance>) {
		val config = UltraHardConfigs.values
		val maxSize = if (BloodMoon.isBloodMoon(level)) config.allianceBloodMoonMaxSize else config.allianceMaxSize
		val radius = config.allianceFormRadius
		val radiusSqr = radius * radius

		val candidates = trackedHostiles[level]?.filter { mob ->
			mob.isAlive && !mob.isRemoved && memberToAlliance[mob] == null && canJoinAllianceNow(mob)
		}.orEmpty()

		for (mob in candidates) {
			if (memberToAlliance[mob] != null) continue
			val faction = classifyFaction(mob) ?: continue

			// 优先加入附近未满员的同阵营联盟
			val existing = alliances
				.filter { it.faction == faction && it.liveMembers().size < maxSize }
				.minByOrNull { al -> al.liveMembers().minOfOrNull { it.distanceToSqr(mob) } ?: Double.MAX_VALUE }
			if (existing != null) {
				val nearestDist = existing.liveMembers().minOfOrNull { it.distanceToSqr(mob) } ?: Double.MAX_VALUE
				if (nearestDist <= radiusSqr) {
					addMember(existing, mob)
					continue
				}
			}

			// 否则寻找附近 16 格内至少 1 只同阵营散兵结盟
			val partner = candidates.firstOrNull { other ->
				other !== mob &&
					memberToAlliance[other] == null &&
					classifyFaction(other) == faction &&
					other.distanceToSqr(mob) <= 16.0 * 16.0
			} ?: continue

			val created = MobAlliance(idCounter.getAndIncrement(), faction, level)
			alliances.add(created)
			addMember(created, mob)
			addMember(created, partner)
			created.dirtyReallocate = true
		}

		// 合并相距 12 格以内、合计人数不超过上限的同阵营小联盟
		var i = 0
		while (i < alliances.size) {
			val a = alliances[i]
			val aMembers = a.liveMembers()
			if (aMembers.isEmpty()) {
				i++
				continue
			}
			val anchorA = a.commander() ?: aMembers[0]
			var merged = false
			var j = i + 1
			while (j < alliances.size) {
				val b = alliances[j]
				if (b.faction != a.faction) {
					j++
					continue
				}
				val bMembers = b.liveMembers()
				if (aMembers.size + bMembers.size > maxSize || bMembers.isEmpty()) {
					j++
					continue
				}
				val anchorB = b.commander() ?: bMembers[0]
				if (anchorA.distanceToSqr(anchorB) <= 12.0 * 12.0) {
					for (m in bMembers) addMember(a, m)
					alliances.removeAt(j)
					a.dirtyReallocate = true
					merged = true
					break
				}
				j++
			}
			if (!merged) i++
		}
	}

	private fun addMember(alliance: MobAlliance, mob: Mob) {
		alliance.members[mob.uuid] = WeakReference(mob)
		memberToAlliance[mob] = alliance
		alliance.dirtyReallocate = true
	}

	private fun removeMember(mob: Mob, killed: Boolean) {
		val alliance = memberToAlliance.remove(mob) ?: return
		alliance.members.remove(mob.uuid)
		alliance.tasks.remove(mob.uuid)
		clearDebugName(mob)

		val level = alliance.level
		val survivors = alliance.liveMembers()
		if (!killed || survivors.isEmpty()) return

		val now = level.gameTime
		if (alliance.commanderId == mob.uuid) {
			// 队长被玩家斩首！全队陷入 4 秒「群龙无首」混乱并立刻播放抱头慌张动作，随后副官继任。
			alliance.commanderId = null
			alliance.disruptedUntil = now + AllianceTaskAllocator.DISRUPTION_TICKS
			for (survivor in survivors) {
				MobActionBroadcaster.playAction(level, survivor, MobAction.DISRUPTED_STAGGER, 60, false)
			}
		} else {
			// 普通队友阵亡 -> 触发全盟「同仇敌忾（AVENGE）」士气激励与战吼！
			val leader = alliance.commander() ?: survivors[0]
			emitSignal(level, leader, SignalType.AVENGE, mob.position(), 80L)
			for (survivor in survivors) {
				survivor.addEffect(MobEffectInstance(MobEffects.SPEED, 100, 0, true, false, false))
			}
		}
		alliance.dirtyReallocate = true
	}

	private fun toSnapshot(mob: Mob, alliance: MobAlliance, target: ServerPlayer?): MemberSnapshot {
		val archetype = classifyArchetype(mob)
		val hpRatio = if (mob.maxHealth > 0f) (mob.health / mob.maxHealth).coerceIn(0f, 1f) else 1f
		val dist = target?.let { kotlin.math.sqrt(mob.distanceToSqr(it)) } ?: 0.0
		val boostEligible = mob is Zombie && !mob.isPassenger && !mob.isInWater
		return MemberSnapshot(
			id = mob.uuid,
			archetype = archetype,
			isElite = EliteMob.isElite(mob),
			isArmed = !mob.mainHandItem.isEmpty,
			isZombieBoostEligible = boostEligible,
			healthRatio = hpRatio,
			x = mob.x,
			y = mob.y,
			z = mob.z,
			distanceToTarget = dist,
			currentTask = alliance.tasks[mob.uuid],
		)
	}

	/** 严守中立边界：末影人、僵尸猪灵、猪灵、白天蜘蛛未激怒时绝不入盟。 */
	private fun canJoinAllianceNow(mob: Mob): Boolean {
		if (!isEligibleHostileType(mob)) return false
		if (mob is EnderMan || mob is ZombifiedPiglin || mob is Piglin) {
			return mob.target is ServerPlayer
		}
		if (mob is Spider && mob !is CaveSpider) {
			// 白天蜘蛛保持原版中立，除非已经进入交战状态
			val dayTime = Math.floorMod(mob.level().defaultClockTime, 24_000L)
			if (dayTime < 13_000L && mob.target == null) return false
		}
		return true
	}

	private fun canAcceptSharedTarget(mob: Mob, target: ServerPlayer): Boolean {
		if (mob is EnderMan || mob is ZombifiedPiglin || mob is Piglin) {
			return mob.target != null
		}
		return mob.canAttack(target)
	}

	private fun isEligibleHostileType(mob: Mob): Boolean {
		if (mob is EnderDragon || mob is WitherBoss || mob is Warden || mob is Shulker || mob is Phantom) return false
		return classifyFaction(mob) != null
	}

	fun classifyFaction(mob: Mob): AllianceFaction? = when (mob) {
		is Pillager, is Vindicator, is Evoker, is Ravager -> AllianceFaction.ILLAGER_WARBAND
		is Witch -> {
			// 袭击中的女巫归入灾厄战团，野外生成的女巫归入暗夜盟约
			if (mob.hasActiveRaid()) AllianceFaction.ILLAGER_WARBAND else AllianceFaction.NIGHT_PACT
		}
		is WitherSkeleton, is Blaze, is Piglin, is PiglinBrute, is ZombifiedPiglin -> AllianceFaction.NETHER_LEGION
		is EnderMan, is Endermite, is Silverfish -> AllianceFaction.VOID_SWARM
		is Zombie, is AbstractSkeleton, is Spider, is Creeper -> AllianceFaction.NIGHT_PACT
		else -> null
	}

	fun classifyArchetype(mob: Mob): MemberArchetype = when (mob) {
		is Evoker -> MemberArchetype.COMMANDER_CASTER
		is Witch -> MemberArchetype.MEDIC_ALCHEMIST
		is Vindicator, is Ravager, is PiglinBrute -> MemberArchetype.SHIELD_BREAKER
		is AbstractSkeleton -> {
			val hasBow = mob.mainHandItem.`is`(Items.BOW) || mob.offhandItem.`is`(Items.BOW)
			if (mob is WitherSkeleton && !hasBow) MemberArchetype.MELEE_BRUISER else MemberArchetype.RANGED_SNIPER
		}
		is Pillager, is Blaze -> MemberArchetype.RANGED_SNIPER
		is Spider, is EnderMan -> MemberArchetype.FLANK_PREDATOR
		is Creeper -> MemberArchetype.BREACHER_BOMBER
		is Silverfish, is Endermite -> MemberArchetype.SWARM_HARASSER
		is Zombie -> if (mob.isBaby) MemberArchetype.SWARM_HARASSER else MemberArchetype.MELEE_BRUISER
		else -> MemberArchetype.MELEE_BRUISER
	}

	private fun isPlayerHealing(player: ServerPlayer): Boolean {
		if (!player.isUsingItem) return false
		val item = player.useItem
		return item.has(net.minecraft.core.component.DataComponents.FOOD) ||
			item.`is`(Items.POTION) ||
			item.`is`(com.nanagokyuu.ultrahard.recovery.UltraHardRecoveryItems.SIMPLE_BANDAGE) ||
			item.`is`(com.nanagokyuu.ultrahard.recovery.UltraHardRecoveryItems.NOURISHING_SOUP)
	}

	private fun updateDebugName(mob: Mob, alliance: MobAlliance, task: AssignedTask) {
		// 不覆盖精英怪自带的多词条彩色名，仅给普通怪或带 debug 标签的怪显示实时看板
		if (EliteMob.isElite(mob) && !mob.entityTags().contains(DEBUG_TAG)) return
		mob.addTag(DEBUG_TAG)
		val isCmd = mob.uuid == alliance.commanderId
		val prefix = Component.literal(if (isCmd) "[★#${alliance.serial}] " else "[#${alliance.serial}] ")
			.withStyle(if (isCmd) ChatFormatting.GOLD else ChatFormatting.AQUA)
		val roleText = Component.translatable(task.role.translationKey)
			.withStyle(if (task.urgent) ChatFormatting.RED else ChatFormatting.GRAY)
		mob.customName = Component.empty()
			.append(prefix)
			.append(mob.type.description.copy().withStyle(ChatFormatting.WHITE))
			.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
			.append(roleText)
		mob.isCustomNameVisible = true
	}

	private fun clearDebugName(mob: Mob) {
		if (mob.removeTag(DEBUG_TAG)) {
			mob.customName = null
			mob.isCustomNameVisible = false
		}
	}

	fun clearAll() {
		alliancesByLevel.clear()
		memberToAlliance.clear()
		trackedHostiles.clear()
		debugOverlayEnabled = false
	}
}
