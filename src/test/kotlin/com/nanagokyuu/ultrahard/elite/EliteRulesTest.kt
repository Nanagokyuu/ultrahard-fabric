package com.nanagokyuu.ultrahard.elite

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EliteRulesTest {
	@Test
	fun `single roll distributes affix counts cleanly without double rolling`() {
		assertEquals(3, EliteRules.rollAffixCount(0.001f, 0.08f, 0.02f, 0.003f))
		assertEquals(2, EliteRules.rollAffixCount(0.015f, 0.08f, 0.02f, 0.003f))
		assertEquals(1, EliteRules.rollAffixCount(0.050f, 0.08f, 0.02f, 0.003f))
		assertEquals(0, EliteRules.rollAffixCount(0.150f, 0.08f, 0.02f, 0.003f))
		// Blood moon multiplier boosts chance cleanly
		assertEquals(1, EliteRules.rollAffixCount(0.150f, 0.08f, 0.02f, 0.003f, chanceMultiplier = 1.8f))
	}

	@Test
	fun `blazing and umbral are mutually exclusive and necromancer is undead only`() {
		val pool = listOf(EliteAffix.BLAZING, EliteAffix.UMBRAL, EliteAffix.NECROMANCER, EliteAffix.BULWARK)
		val livingSelected = EliteRules.selectAffixes(3, isUndead = false, shuffledPool = pool)
		assertTrue(EliteAffix.BLAZING in livingSelected)
		assertFalse(EliteAffix.UMBRAL in livingSelected)
		assertFalse(EliteAffix.NECROMANCER in livingSelected)
		assertTrue(EliteAffix.BULWARK in livingSelected)

		val undeadSelected = EliteRules.selectAffixes(3, isUndead = true, shuffledPool = pool)
		assertEquals(listOf(EliteAffix.BLAZING, EliteAffix.NECROMANCER, EliteAffix.BULWARK), undeadSelected)
	}

	@Test
	fun `umbral light rules cloak in darkness and expose under torch or fire`() {
		assertTrue(EliteRules.isUmbralCloaked(blockLight = 0, isOnFire = false, isGlowing = false))
		assertTrue(EliteRules.isUmbralCloaked(blockLight = 4, isOnFire = false, isGlowing = false))
		assertFalse(EliteRules.isUmbralCloaked(blockLight = 5, isOnFire = false, isGlowing = false))
		assertFalse(EliteRules.isUmbralCloaked(blockLight = 0, isOnFire = true, isGlowing = false))

		assertTrue(EliteRules.isUmbralExposed(blockLight = 8, isOnFire = false, isGlowing = false))
		assertTrue(EliteRules.isUmbralExposed(blockLight = 0, isOnFire = true, isGlowing = false))
		assertTrue(EliteRules.isUmbralExposed(blockLight = 0, isOnFire = false, isGlowing = true))
		assertFalse(EliteRules.isUmbralExposed(blockLight = 4, isOnFire = false, isGlowing = false))
	}
}
