package com.nanagokyuu.ultrahard.ai.alliance

import java.util.UUID
import kotlin.math.sqrt

/**
 * 纯函数多智能体任务分配引擎与指挥官选举器（零 Minecraft 运行时依赖，100% 单元测试验证）。
 * 彻底解决实战混乱：
 * 1. 每只怪物同一时刻仅持有一张任务卡，并享有最小租期（默认 40 tick）防原地抖动；
 * 2. 紧急信号（避爆 > 残血护卫/急救 > 打断回血）可立即抢占租期体现组织团结；
 * 3. 正面牵制上限 1～2 名，其余近战/蜘蛛自动分流左右侧翼包抄；
 * 4. 玩家站 2 格高台逃课时，自动将柱脚两只僵尸成对指派为 BOOST_BASE + BOOST_JUMPER 协同托举。
 */
object AllianceTaskAllocator {
	const val DEFAULT_LEASE_TICKS = 40L
	const val DISRUPTION_TICKS = 80L
	private const val EVADE_BLAST_RADIUS = 5.2

	/** 推举联盟指挥官：综合兵种权威、精英加权、武装度与健康状态，按 UUID 稳定打破平局。 */
	fun electCommander(members: List<MemberSnapshot>): UUID? =
		members.maxWithOrNull(
			compareBy<MemberSnapshot> {
				it.archetype.leadershipScore +
					(if (it.isElite) 20 else 0) +
					(if (it.isArmed) 8 else 0) +
					(it.healthRatio * 10f).toInt()
			}.thenBy { it.id },
		)?.id

	/** 纯几何判断玩家是否处于 2 格高台逃课位（1.45～2.85 格高差且水平 <= 2.6 格；3 格高台不越权触发）。 */
	fun isPillarCheesePosition(mobX: Double, mobY: Double, mobZ: Double, target: TargetSituation): Boolean {
		val dy = target.y - mobY
		if (dy < 1.45 || dy > 2.85) return false
		val dx = target.x - mobX
		val dz = target.z - mobZ
		return dx * dx + dz * dz <= 2.6 * 2.6
	}

	/** 玩家正视判定（用于苦力怕盲区潜行、正面对峙与末影人决斗）。 */
	fun isLookingAt(
		lookX: Double,
		lookZ: Double,
		viewerX: Double,
		viewerZ: Double,
		subjectX: Double,
		subjectZ: Double,
		threshold: Double,
	): Boolean {
		val dx = subjectX - viewerX
		val dz = subjectZ - viewerZ
		val len = sqrt(dx * dx + dz * dz)
		if (len < 1e-4) return true
		val lookLen = sqrt(lookX * lookX + lookZ * lookZ)
		if (lookLen < 1e-4) return false
		val dot = (lookX / lookLen) * (dx / len) + (lookZ / lookLen) * (dz / len)
		return dot >= threshold
	}

	/** 线段到点距离判定友军是否挡住远程射界（纯 3D 几何）。 */
	fun isLineOfFireBlockedByAlly(
		shooterX: Double,
		shooterY: Double,
		shooterZ: Double,
		targetX: Double,
		targetY: Double,
		targetZ: Double,
		allyX: Double,
		allyY: Double,
		allyZ: Double,
		clearanceRadius: Double = 0.85,
	): Boolean {
		val vx = targetX - shooterX
		val vy = targetY - shooterY
		val vz = targetZ - shooterZ
		val lenSq = vx * vx + vy * vy + vz * vz
		if (lenSq < 0.25) return false
		val wx = allyX - shooterX
		val wy = allyY - shooterY
		val wz = allyZ - shooterZ
		val proj = (wx * vx + wy * vy + wz * vz) / lenSq
		if (proj <= 0.08 || proj >= 0.94) return false
		val px = shooterX + vx * proj
		val py = shooterY + vy * proj
		val pz = shooterZ + vz * proj
		val dx = allyX - px
		val dy = allyY - py
		val dz = allyZ - pz
		return dx * dx + dy * dy + dz * dz <= clearanceRadius * clearanceRadius
	}

	/**
	 * 核心分配函数：为联盟内每一名存活成员计算唯一任务卡。
	 */
	fun allocateTasks(
		members: List<MemberSnapshot>,
		commanderId: UUID?,
		target: TargetSituation?,
		signals: List<ActiveSignal>,
		nowTick: Long,
		disrupted: Boolean,
		pillarBoostEnabled: Boolean = true,
	): Map<UUID, AssignedTask> {
		if (members.isEmpty()) return emptyMap()

		// 脱战状态：指挥官带队巡逻，其余成员列队护送。
		if (target == null) {
			return members.associate { member ->
				member.id to AssignedTask(
					role = TaskRole.PATROL_ESCORT,
					focusEntityId = commanderId?.takeIf { it != member.id },
					assignedAtTick = nowTick,
					leaseUntilTick = nowTick + DEFAULT_LEASE_TICKS,
				)
			}
		}

		val result = LinkedHashMap<UUID, AssignedTask>(members.size)
		val remaining = members.sortedBy { it.id }.toMutableList()
		val activeSignals = signals.filter { nowTick <= it.expiresAtTick }

		// ── 阶段 1：最高优紧急信号 —— 苦力怕引爆避让（CREEPER_ARMED） ──
		val blastSignals = activeSignals.filter { it.type == SignalType.CREEPER_ARMED }
		if (blastSignals.isNotEmpty()) {
			val iterator = remaining.iterator()
			while (iterator.hasNext()) {
				val member = iterator.next()
				if (member.archetype == MemberArchetype.BREACHER_BOMBER) continue
				val nearestBlast = blastSignals.firstOrNull { sig ->
					dist(member.x, member.y, member.z, sig.x, sig.y, sig.z) <= EVADE_BLAST_RADIUS
				}
				if (nearestBlast != null) {
					result[member.id] = AssignedTask(
						role = TaskRole.EVADE_BLAST,
						focusEntityId = nearestBlast.senderId,
						assignedAtTick = nowTick,
						leaseUntilTick = nowTick + 30L,
						urgent = true,
					)
					iterator.remove()
				}
			}
		}

		// 若处于队长阵亡后的 4 秒群龙无首混乱期，除紧急避爆外保留原任务/暂不精密重组。
		if (disrupted) {
			for (member in remaining) {
				result[member.id] = member.currentTask ?: AssignedTask(
					role = defaultSoloRole(member.archetype),
					assignedAtTick = nowTick,
					leaseUntilTick = nowTick + 20L,
				)
			}
			return result
		}

		// ── 阶段 2：组织团结紧急救场 —— 残血求援（DISTRESS） ──
		val distressSignals = activeSignals.filter { it.type == SignalType.DISTRESS }
		for (sig in distressSignals) {
			val victim = members.firstOrNull { it.id == sig.senderId } ?: continue
			// 优先派 1 名女巫急救
			val medic = remaining
				.filter { it.archetype == MemberArchetype.MEDIC_ALCHEMIST && it.id != victim.id }
				.minByOrNull { dist(it.x, it.y, it.z, victim.x, victim.y, victim.z) }
			if (medic != null) {
				result[medic.id] = AssignedTask(
					role = TaskRole.MEDIC_SUPPORT,
					focusEntityId = victim.id,
					assignedAtTick = nowTick,
					leaseUntilTick = nowTick + 50L,
					urgent = true,
				)
				remaining.remove(medic)
			}

			// 立即调度 1 名健康近战肉盾转身担任「贴身护卫」横插挡刀！
			val bodyguard = remaining
				.filter {
					it.id != victim.id &&
						!it.archetype.isRanged &&
						it.archetype != MemberArchetype.BREACHER_BOMBER &&
						it.healthRatio >= 0.40f
				}
				.minByOrNull { dist(it.x, it.y, it.z, victim.x, victim.y, victim.z) }
			if (bodyguard != null) {
				result[bodyguard.id] = AssignedTask(
					role = TaskRole.BODYGUARD,
					focusEntityId = victim.id,
					assignedAtTick = nowTick,
					leaseUntilTick = nowTick + 60L,
					urgent = true,
				)
				remaining.remove(bodyguard)
			}
		}

		// ── 阶段 3：打断玩家回血警报（PLAYER_HEALING） ──
		val healingAlert = target.isHealing || activeSignals.any { it.type == SignalType.PLAYER_HEALING }
		if (healingAlert) {
			val interrupter = remaining
				.filter {
					it.archetype == MemberArchetype.FLANK_PREDATOR ||
						it.archetype == MemberArchetype.SWARM_HARASSER ||
						it.archetype == MemberArchetype.MELEE_BRUISER ||
						it.archetype == MemberArchetype.SHIELD_BREAKER
				}
				.sortedWith(
					compareBy<MemberSnapshot> {
						when (it.archetype) {
							MemberArchetype.FLANK_PREDATOR -> 0
							MemberArchetype.SWARM_HARASSER -> 1
							MemberArchetype.SHIELD_BREAKER -> 2
							else -> 3
						}
					}.thenBy { it.distanceToTarget },
				)
				.firstOrNull()
			if (interrupter != null) {
				result[interrupter.id] = AssignedTask(
					role = TaskRole.INTERRUPTER,
					assignedAtTick = nowTick,
					leaseUntilTick = nowTick + 45L,
					urgent = true,
				)
				remaining.remove(interrupter)
			}
		}

		// ── 阶段 4：僵尸双人协同搭人梯（反 2 格高台逃课） ──
		if (pillarBoostEnabled) {
			val pillarZombies = remaining.filter {
				it.isZombieBoostEligible && isPillarCheesePosition(it.x, it.y, it.z, target)
			}
			if (pillarZombies.size >= 2) {
				val base = pillarZombies[0]
				val jumper = pillarZombies[1]
				result[base.id] = AssignedTask(
					role = TaskRole.BREACHER_FLUSH,
					subRole = TaskSubRole.BOOST_BASE,
					focusEntityId = jumper.id,
					assignedAtTick = nowTick,
					leaseUntilTick = nowTick + 45L,
				)
				result[jumper.id] = AssignedTask(
					role = TaskRole.BREACHER_FLUSH,
					subRole = TaskSubRole.BOOST_JUMPER,
					focusEntityId = base.id,
					assignedAtTick = nowTick,
					leaseUntilTick = nowTick + 45L,
				)
				remaining.remove(base)
				remaining.remove(jumper)
			}
		}

		// ── 阶段 5：尊重未过期租期，防止常规状态下频繁换岗抖动 ──
		var vanguardCount = result.values.count { it.role == TaskRole.VANGUARD_PIN }
		var flankIndex = result.values.count { it.role == TaskRole.FLANK_AMBUSHER }
		val snaredSignal = target.isSnared || activeSignals.any { it.type == SignalType.TARGET_SNARED }
		val fortifiedSignal = target.isBlocking || activeSignals.any { it.type == SignalType.TARGET_FORTIFIED }

		val leaseIter = remaining.iterator()
		while (leaseIter.hasNext()) {
			val member = leaseIter.next()
			val current = member.currentTask
			if (current != null && !current.urgent && nowTick < current.leaseUntilTick && current.role != TaskRole.PATROL_ESCORT) {
				// 蛛网集火信号升级远程为优先狙击
				val refreshed = if (snaredSignal && current.role == TaskRole.OVERWATCH_SNIPER) {
					current.copy(subRole = TaskSubRole.SNIPE_PRIORITY)
				} else current
				result[member.id] = refreshed
				if (refreshed.role == TaskRole.VANGUARD_PIN) vanguardCount++
				if (refreshed.role == TaskRole.FLANK_AMBUSHER) flankIndex++
				leaseIter.remove()
			}
		}

		// ── 阶段 6：常规职业分工 ──
		// 6a. 支援与指挥施法者 -> MEDIC_SUPPORT
		val supports = remaining.filter { it.archetype.isSupport }
		for (sup in supports) {
			result[sup.id] = AssignedTask(
				role = TaskRole.MEDIC_SUPPORT,
				assignedAtTick = nowTick,
				leaseUntilTick = nowTick + DEFAULT_LEASE_TICKS,
			)
			remaining.remove(sup)
		}

		// 6b. 远程狙击手 -> OVERWATCH_SNIPER
		val ranged = remaining.filter { it.archetype.isRanged }
		for (archer in ranged) {
			result[archer.id] = AssignedTask(
				role = TaskRole.OVERWATCH_SNIPER,
				subRole = if (snaredSignal) TaskSubRole.SNIPE_PRIORITY else TaskSubRole.NONE,
				assignedAtTick = nowTick,
				leaseUntilTick = nowTick + DEFAULT_LEASE_TICKS,
			)
			remaining.remove(archer)
		}

		// 6c. 破阵专家（苦力怕 / 面对举盾时的卫道士与劫掠兽）-> BREACHER_FLUSH
		val breachers = remaining.filter {
			it.archetype == MemberArchetype.BREACHER_BOMBER ||
				(fortifiedSignal && it.archetype == MemberArchetype.SHIELD_BREAKER)
		}
		for (breacher in breachers) {
			result[breacher.id] = AssignedTask(
				role = TaskRole.BREACHER_FLUSH,
				assignedAtTick = nowTick,
				leaseUntilTick = nowTick + DEFAULT_LEASE_TICKS,
			)
			remaining.remove(breacher)
		}

		// 6d. 前排牵制（上限 1～2 名，优先选择武装、高血量、重型近战）
		val maxVanguard = if (members.size >= 5) 2 else 1
		val meleeCandidates = remaining
			.filter { it.archetype == MemberArchetype.MELEE_BRUISER || it.archetype == MemberArchetype.SHIELD_BREAKER }
			.sortedWith(
				compareByDescending<MemberSnapshot> { it.isArmed }
					.thenByDescending { it.archetype == MemberArchetype.SHIELD_BREAKER }
					.thenByDescending { it.healthRatio }
					.thenBy { it.distanceToTarget },
			)
		for (bruiser in meleeCandidates) {
			if (vanguardCount >= maxVanguard) break
			result[bruiser.id] = AssignedTask(
				role = TaskRole.VANGUARD_PIN,
				assignedAtTick = nowTick,
				leaseUntilTick = nowTick + DEFAULT_LEASE_TICKS,
			)
			vanguardCount++
			remaining.remove(bruiser)
		}

		// 6e. 剩余近战、蜘蛛、虫群全部交替分配左右翼包抄（FLANK_AMBUSHER）
		for (flanker in remaining) {
			val side = if (flankIndex % 2 == 0) TaskSubRole.FLANK_LEFT else TaskSubRole.FLANK_RIGHT
			flankIndex++
			result[flanker.id] = AssignedTask(
				role = TaskRole.FLANK_AMBUSHER,
				subRole = side,
				assignedAtTick = nowTick,
				leaseUntilTick = nowTick + DEFAULT_LEASE_TICKS,
			)
		}

		return result
	}

	private fun defaultSoloRole(archetype: MemberArchetype): TaskRole = when {
		archetype.isSupport -> TaskRole.MEDIC_SUPPORT
		archetype.isRanged -> TaskRole.OVERWATCH_SNIPER
		archetype == MemberArchetype.BREACHER_BOMBER -> TaskRole.BREACHER_FLUSH
		archetype == MemberArchetype.FLANK_PREDATOR || archetype == MemberArchetype.SWARM_HARASSER -> TaskRole.FLANK_AMBUSHER
		else -> TaskRole.VANGUARD_PIN
	}

	private fun dist(x1: Double, y1: Double, z1: Double, x2: Double, y2: Double, z2: Double): Double {
		val dx = x1 - x2
		val dy = y1 - y2
		val dz = z1 - z2
		return sqrt(dx * dx + dy * dy + dz * dz)
	}
}
