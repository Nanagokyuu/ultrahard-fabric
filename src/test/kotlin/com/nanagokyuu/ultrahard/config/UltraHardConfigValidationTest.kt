package com.nanagokyuu.ultrahard.config

import com.google.gson.Gson
import com.google.gson.JsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class UltraHardConfigValidationTest {
	private val gson = Gson()
	private val defaults: JsonObject = gson.toJsonTree(UltraHardConfig()).asJsonObject

	@Test
	fun `default configuration passes validation unchanged`() {
		val validated = UltraHardConfigValidation.validate(defaults, defaults)
		assertEquals(3.0, validated.get("bloodMoonNightMultiplier").asDouble, 1e-6)
		assertEquals(1.5, validated.get("durabilityDamageMultiplier").asDouble, 1e-6)
		assertEquals(8, validated.get("bloodMoonFirstDay").asInt)
		assertEquals(18, validated.get("bloodMoonMaxMobsPerPlayer").asInt)
		assertEquals(25, validated.get("eliteExperiencePerAffix").asInt)
		assertEquals(6, validated.get("allianceMaxSize").asInt)
		assertEquals(8, validated.get("allianceBloodMoonMaxSize").asInt)
		assertEquals(0.2, validated.get("allianceFriendlyFireMultiplier").asDouble, 1e-6)
		assertTrue(validated.get("zombiePillarBoostEnabled").asBoolean)
		assertTrue(validated.get("spiderWebSpitEnabled").asBoolean)
		assertFalse(validated.get("creeperSiegeBreachBlocks").asBoolean)
	}

	@Test
	fun `bloodMoonNightMultiplier rejects zero and accepts valid range`() {
		val zeroSource = defaults.deepCopy().apply { addProperty("bloodMoonNightMultiplier", 0.0) }
		val fixedZero = UltraHardConfigValidation.validate(zeroSource, defaults)
		assertEquals(3.0, fixedZero.get("bloodMoonNightMultiplier").asDouble, 1e-6)

		val customSource = defaults.deepCopy().apply { addProperty("bloodMoonNightMultiplier", 2.5) }
		val keptCustom = UltraHardConfigValidation.validate(customSource, defaults)
		assertEquals(2.5, keptCustom.get("bloodMoonNightMultiplier").asDouble, 1e-6)
	}

	@Test
	fun `boolean config fields reject non-boolean values and keep valid booleans`() {
		val invalidBool = defaults.deepCopy().apply { addProperty("creeperSiegeBreachBlocks", "yes") }
		val fixed = UltraHardConfigValidation.validate(invalidBool, defaults)
		assertFalse(fixed.get("creeperSiegeBreachBlocks").asBoolean)

		val validTrue = defaults.deepCopy().apply { addProperty("creeperSiegeBreachBlocks", true) }
		val kept = UltraHardConfigValidation.validate(validTrue, defaults)
		assertTrue(kept.get("creeperSiegeBreachBlocks").asBoolean)
	}

	@Test
	fun `sleepHealingMinimum greater than maximum falls back cleanly without crashing`() {
		val inverted = defaults.deepCopy().apply {
			addProperty("sleepHealingMinimum", 14.0)
			addProperty("sleepHealingMaximum", 6.0)
		}
		val validated = UltraHardConfigValidation.validate(inverted, defaults)
		assertEquals(6.0, validated.get("sleepHealingMinimum").asDouble, 1e-6)
		assertEquals(12.0, validated.get("sleepHealingMaximum").asDouble, 1e-6)
	}

	@Test
	fun `allianceBloodMoonMaxSize smaller than allianceMaxSize falls back to defaults`() {
		val inverted = defaults.deepCopy().apply {
			addProperty("allianceMaxSize", 10)
			addProperty("allianceBloodMoonMaxSize", 4)
		}
		val validated = UltraHardConfigValidation.validate(inverted, defaults)
		assertEquals(6, validated.get("allianceMaxSize").asInt)
		assertEquals(8, validated.get("allianceBloodMoonMaxSize").asInt)
	}

	@Test
	fun `v4 to v6 migration removes retired keys and upgrades defaults`() {
		val oldJson = JsonObject().apply {
			addProperty("configVersion", 4)
			addProperty("armorDamageScaling", 0.04)
			addProperty("playerAttackCapFraction", 0.25)
			addProperty("durabilityDamageMultiplier", 2)
			addProperty("skeletonArrowInaccuracy", 0.0)
			addProperty("eliteSingleChance", 0.25)
			addProperty("zombieCoordinationRadius", 10.0)
			addProperty("witchHealRadius", 20.0)
		}
		val changed = UltraHardConfigs.migrate(oldJson)
		assertTrue(changed)
		assertFalse(oldJson.has("armorDamageScaling"))
		assertFalse(oldJson.has("playerAttackCapFraction"))
		assertFalse(oldJson.has("zombieCoordinationRadius"))
		assertFalse(oldJson.has("witchHealRadius"))
		assertEquals(6, oldJson.get("configVersion").asInt)
		assertEquals(1.5f, oldJson.get("durabilityDamageMultiplier").asFloat, 1e-6f)
		assertEquals(1.5f, oldJson.get("skeletonArrowInaccuracy").asFloat, 1e-6f)
		assertEquals(0.08f, oldJson.get("eliteSingleChance").asFloat, 1e-6f)
	}
}
