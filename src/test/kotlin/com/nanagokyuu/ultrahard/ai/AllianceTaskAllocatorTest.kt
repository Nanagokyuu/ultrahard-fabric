package com.nanagokyuu.ultrahard.ai

import com.nanagokyuu.ultrahard.ai.alliance.ActiveSignal
import com.nanagokyuu.ultrahard.ai.alliance.AllianceTaskAllocator
import com.nanagokyuu.ultrahard.ai.alliance.AssignedTask
import com.nanagokyuu.ultrahard.ai.alliance.MemberArchetype
import com.nanagokyuu.ultrahard.ai.alliance.MemberSnapshot
import com.nanagokyuu.ultrahard.ai.alliance.SignalType
import com.nanagokyuu.ultrahard.ai.alliance.TargetSituation
import com.nanagokyuu.ultrahard.ai.alliance.TaskRole
import com.nanagokyuu.ultrahard.ai.alliance.TaskSubRole
import java.util.UUID
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AllianceTaskAllocatorTest {
	private fun id(n: Int): UUID = UUID(0L, n.toLong())

	private fun member(
		n: Int,
		archetype: MemberArchetype,
		x: Double = 0.0,
		y: Double = 64.0,
		z: Double = 0.0,
		hp: Float = 1.0f,
		isElite: Boolean = false,
		isArmed: Boolean = false,
		boostEligible: Boolean = archetype == MemberArchetype.MELEE_BRUISER,
		dist: Double = 8.0,
		currentTask: AssignedTask? = null,
	) = MemberSnapshot(
		id = id(n),
		archetype = archetype,
		isElite = isElite,
		isArmed = isArmed,
		isZombieBoostEligible = boostEligible,
		healthRatio = hp,
		x = x,
		y = y,
		z = z,
		distanceToTarget = dist,
		currentTask = currentTask,
	)

	@Test
	fun `mixed 5-mob night pact divides cleanly into vanguard, flanks, sniper, and medic`() {
		val zombieA = member(1, MemberArchetype.MELEE_BRUISER, isArmed = true, dist = 5.0)
		val zombieB = member(2, MemberArchetype.MELEE_BRUISER, isArmed = true, dist = 6.0)
		val spider = member(3, MemberArchetype.FLANK_PREDATOR, boostEligible = false, dist = 7.0)
		val skeleton = member(4, MemberArchetype.RANGED_SNIPER, boostEligible = false, dist = 12.0)
		val witch = member(5, MemberArchetype.MEDIC_ALCHEMIST, boostEligible = false, dist = 13.0)

		val members = listOf(zombieA, zombieB, spider, skeleton, witch)
		val commander = AllianceTaskAllocator.electCommander(members)
		assertEquals(witch.id, commander)

		val tasks = AllianceTaskAllocator.allocateTasks(
			members = members,
			commanderId = commander,
			target = TargetSituation(10.0, 64.0, 0.0),
			signals = emptyList(),
			nowTick = 100L,
			disrupted = false,
		)

		assertEquals(TaskRole.MEDIC_SUPPORT, tasks[witch.id]?.role)
		assertEquals(TaskRole.OVERWATCH_SNIPER, tasks[skeleton.id]?.role)
		assertEquals(TaskRole.VANGUARD_PIN, tasks[zombieA.id]?.role)
		assertEquals(TaskRole.VANGUARD_PIN, tasks[zombieB.id]?.role)
		assertEquals(TaskRole.FLANK_AMBUSHER, tasks[spider.id]?.role)
	}

	@Test
	fun `distress signal immediately assigns bodyguard and medic urgently overriding normal duties`() {
		val zombie = member(1, MemberArchetype.MELEE_BRUISER, x = 2.0, z = 0.0, hp = 0.9f)
		val skeleton = member(2, MemberArchetype.RANGED_SNIPER, x = 0.0, z = 0.0, hp = 0.3f, boostEligible = false)
		val witch = member(3, MemberArchetype.MEDIC_ALCHEMIST, x = 4.0, z = 0.0, hp = 1.0f, boostEligible = false)

		val distress = ActiveSignal(SignalType.DISTRESS, skeleton.id, 0.0, 64.0, 0.0, expiresAtTick = 180L)
		val tasks = AllianceTaskAllocator.allocateTasks(
			members = listOf(zombie, skeleton, witch),
			commanderId = witch.id,
			target = TargetSituation(10.0, 64.0, 0.0),
			signals = listOf(distress),
			nowTick = 120L,
			disrupted = false,
		)

		assertEquals(TaskRole.BODYGUARD, tasks[zombie.id]?.role)
		assertEquals(skeleton.id, tasks[zombie.id]?.focusEntityId)
		assertTrue(tasks[zombie.id]?.urgent == true)

		assertEquals(TaskRole.MEDIC_SUPPORT, tasks[witch.id]?.role)
		assertEquals(skeleton.id, tasks[witch.id]?.focusEntityId)
		assertTrue(tasks[witch.id]?.urgent == true)
	}

	@Test
	fun `player healing signal dispatches fastest flank predator as urgent interrupter`() {
		val zombie = member(1, MemberArchetype.MELEE_BRUISER, dist = 6.0)
		val spider = member(2, MemberArchetype.FLANK_PREDATOR, boostEligible = false, dist = 9.0)
		val skeleton = member(3, MemberArchetype.RANGED_SNIPER, boostEligible = false, dist = 12.0)

		val healSignal = ActiveSignal(SignalType.PLAYER_HEALING, skeleton.id, 10.0, 64.0, 0.0, expiresAtTick = 200L)
		val tasks = AllianceTaskAllocator.allocateTasks(
			members = listOf(zombie, spider, skeleton),
			commanderId = skeleton.id,
			target = TargetSituation(10.0, 64.0, 0.0, isHealing = true),
			signals = listOf(healSignal),
			nowTick = 150L,
			disrupted = false,
		)

		assertEquals(TaskRole.INTERRUPTER, tasks[spider.id]?.role)
		assertTrue(tasks[spider.id]?.urgent == true)
		assertEquals(TaskRole.VANGUARD_PIN, tasks[zombie.id]?.role)
	}

	@Test
	fun `creeper armed signal forces nearby allies to evade blast even during disruption`() {
		val creeper = member(1, MemberArchetype.BREACHER_BOMBER, x = 0.0, z = 0.0, boostEligible = false)
		val nearZombie = member(2, MemberArchetype.MELEE_BRUISER, x = 2.5, z = 0.0)
		val farSkeleton = member(3, MemberArchetype.RANGED_SNIPER, x = 12.0, z = 0.0, boostEligible = false)

		val armed = ActiveSignal(SignalType.CREEPER_ARMED, creeper.id, 0.0, 64.0, 0.0, expiresAtTick = 150L)
		val tasks = AllianceTaskAllocator.allocateTasks(
			members = listOf(creeper, nearZombie, farSkeleton),
			commanderId = null,
			target = TargetSituation(3.0, 64.0, 0.0),
			signals = listOf(armed),
			nowTick = 120L,
			disrupted = true,
		)

		assertEquals(TaskRole.EVADE_BLAST, tasks[nearZombie.id]?.role)
		assertEquals(creeper.id, tasks[nearZombie.id]?.focusEntityId)
		assertNotEquals(TaskRole.EVADE_BLAST, tasks[creeper.id]?.role)
		assertNotEquals(TaskRole.EVADE_BLAST, tasks[farSkeleton.id]?.role)
	}

	@Test
	fun `commander death elects highest-authority successor deterministically`() {
		val evoker = member(1, MemberArchetype.COMMANDER_CASTER)
		val vindicator = member(2, MemberArchetype.SHIELD_BREAKER, isArmed = true)
		val eliteZombie = member(3, MemberArchetype.MELEE_BRUISER, isElite = true, isArmed = true)

		assertEquals(evoker.id, AllianceTaskAllocator.electCommander(listOf(evoker, vindicator, eliteZombie)))

		// Evoker killed -> vindicator (80+8+10=98) outranks elite zombie (55+20+8+10=93)
		val successor = AllianceTaskAllocator.electCommander(listOf(vindicator, eliteZombie))
		assertEquals(vindicator.id, successor)
	}

	@Test
	fun `unexpired task lease prevents jittery role swapping under normal conditions`() {
		val existingFlank = AssignedTask(
			role = TaskRole.FLANK_AMBUSHER,
			subRole = TaskSubRole.FLANK_LEFT,
			assignedAtTick = 100L,
			leaseUntilTick = 140L,
			urgent = false,
		)
		val zombie = member(1, MemberArchetype.MELEE_BRUISER, isArmed = true, currentTask = existingFlank)
		val skeleton = member(2, MemberArchetype.RANGED_SNIPER, boostEligible = false)

		val tasks = AllianceTaskAllocator.allocateTasks(
			members = listOf(zombie, skeleton),
			commanderId = skeleton.id,
			target = TargetSituation(10.0, 64.0, 0.0),
			signals = emptyList(),
			nowTick = 120L,
			disrupted = false,
		)

		assertEquals(TaskRole.FLANK_AMBUSHER, tasks[zombie.id]?.role)
		assertEquals(TaskSubRole.FLANK_LEFT, tasks[zombie.id]?.subRole)
	}

	@Test
	fun `two zombies beneath a 2-block pillar pair into BOOST_BASE and BOOST_JUMPER while 3-block pillar does not`() {
		val z1 = member(1, MemberArchetype.MELEE_BRUISER, x = 0.5, y = 64.0, z = 0.0)
		val z2 = member(2, MemberArchetype.MELEE_BRUISER, x = -0.5, y = 64.0, z = 0.5)

		val twoBlockTarget = TargetSituation(0.0, 66.0, 0.0)
		assertTrue(AllianceTaskAllocator.isPillarCheesePosition(z1.x, z1.y, z1.z, twoBlockTarget))

		val boostTasks = AllianceTaskAllocator.allocateTasks(
			members = listOf(z1, z2),
			commanderId = z1.id,
			target = twoBlockTarget,
			signals = emptyList(),
			nowTick = 200L,
			disrupted = false,
			pillarBoostEnabled = true,
		)
		val subRoles = setOf(boostTasks[z1.id]?.subRole, boostTasks[z2.id]?.subRole)
		assertEquals(setOf(TaskSubRole.BOOST_BASE, TaskSubRole.BOOST_JUMPER), subRoles)
		assertNotNull(boostTasks[z1.id]?.focusEntityId)
		assertNotNull(boostTasks[z2.id]?.focusEntityId)

		val threeBlockTarget = TargetSituation(0.0, 67.2, 0.0)
		assertFalse(AllianceTaskAllocator.isPillarCheesePosition(z1.x, z1.y, z1.z, threeBlockTarget))
	}

	@Test
	fun `line of fire geometry detects ally blocking shot ray and allows clear flank shots`() {
		assertTrue(
			AllianceTaskAllocator.isLineOfFireBlockedByAlly(
				shooterX = 0.0, shooterY = 65.5, shooterZ = 0.0,
				targetX = 10.0, targetY = 65.5, targetZ = 0.0,
				allyX = 5.0, allyY = 65.5, allyZ = 0.3,
			),
		)
		assertFalse(
			AllianceTaskAllocator.isLineOfFireBlockedByAlly(
				shooterX = 0.0, shooterY = 65.5, shooterZ = 0.0,
				targetX = 10.0, targetY = 65.5, targetZ = 0.0,
				allyX = 5.0, allyY = 65.5, allyZ = 2.5,
			),
		)
	}
}
