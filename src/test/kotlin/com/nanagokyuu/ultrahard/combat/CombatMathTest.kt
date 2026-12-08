package com.nanagokyuu.ultrahard.combat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CombatMathTest {
	@Test
	fun `durability 1_5x scaling splits fractional wear without bias`() {
		assertEquals(2, CombatMath.scaleDurabilityDamage(1, 1.5f, 0.0f))
		assertEquals(2, CombatMath.scaleDurabilityDamage(1, 1.5f, 0.49f))
		assertEquals(1, CombatMath.scaleDurabilityDamage(1, 1.5f, 0.50f))
		assertEquals(1, CombatMath.scaleDurabilityDamage(1, 1.5f, 0.99f))
		assertEquals(3, CombatMath.scaleDurabilityDamage(2, 1.5f, 0.99f))
		assertEquals(0, CombatMath.scaleDurabilityDamage(0, 1.5f, 0.0f))
	}

	@Test
	fun `parry window accounts for vanilla shield raise delay`() {
		// blockDelayTicks = 5, parryWindowTicks = 6 -> ticksUsingItem in 5..11
		assertFalse(CombatMath.isWithinParryWindow(4, 5, 6))
		assertTrue(CombatMath.isWithinParryWindow(5, 5, 6))
		assertTrue(CombatMath.isWithinParryWindow(11, 5, 6))
		assertFalse(CombatMath.isWithinParryWindow(12, 5, 6))
	}

	@Test
	fun `sunder stacks cleanly up to cap`() {
		assertEquals(0, CombatMath.nextSunderAmplifier(null, 3))
		assertEquals(1, CombatMath.nextSunderAmplifier(0, 3))
		assertEquals(2, CombatMath.nextSunderAmplifier(1, 3))
		assertEquals(2, CombatMath.nextSunderAmplifier(2, 3))
	}

	@Test
	fun `gold armor purification and healing bonuses scale cleanly`() {
		assertEquals(1.0f, CombatMath.goldDebuffDurationMultiplier(0, 0.15f), 1e-6f)
		assertEquals(0.70f, CombatMath.goldDebuffDurationMultiplier(2, 0.15f), 1e-6f)
		assertEquals(0.40f, CombatMath.goldDebuffDurationMultiplier(4, 0.15f), 1e-6f)
		assertEquals(1.57f, CombatMath.healingMultiplier(4, 0.08f, wellFed = true, wellFedBonus = 0.25f, healSuppressed = false), 1e-6f)
		assertEquals(0.25f, CombatMath.healingMultiplier(4, 0.08f, wellFed = true, wellFedBonus = 0.25f, healSuppressed = true), 1e-6f)
	}

	@Test
	fun `momentum tiers and damage mitigation are monotonic`() {
		assertEquals(0, CombatMath.momentumTier(0))
		assertEquals(1, CombatMath.momentumTier(10))
		assertEquals(2, CombatMath.momentumTier(25))
		assertEquals(3, CombatMath.momentumTier(45))
		assertEquals(4, CombatMath.momentumTier(70))
		assertEquals(5, CombatMath.momentumTier(90))
		assertEquals(1.0f, CombatMath.momentumIncomingDamageMultiplier(0), 1e-6f)
		assertEquals(0.85f, CombatMath.momentumIncomingDamageMultiplier(100), 1e-6f)
	}

	@Test
	fun `bulwark and campfire cap bounds are accurate`() {
		assertEquals(0.60f, CombatMath.bulwarkDamageMultiplier(isBroken = false, isFrontalHit = true), 1e-6f)
		assertEquals(1.00f, CombatMath.bulwarkDamageMultiplier(isBroken = false, isFrontalHit = false), 1e-6f)
		assertEquals(1.25f, CombatMath.bulwarkDamageMultiplier(isBroken = true, isFrontalHit = true), 1e-6f)
		assertEquals(12.0f, CombatMath.campfireHealCap(20.0f, false, 0.6f, 0.7f), 1e-6f)
		assertEquals(14.0f, CombatMath.campfireHealCap(20.0f, true, 0.6f, 0.7f), 1e-6f)
	}
}
