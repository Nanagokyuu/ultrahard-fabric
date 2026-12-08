package com.nanagokyuu.ultrahard.config

import com.google.gson.JsonObject
import org.slf4j.LoggerFactory

/** 每个字段都有明确边界；布尔值、类型错误、非有限数、整数小数、越界值与交叉约束分别回退。 */
internal object UltraHardConfigValidation {
	private val logger = LoggerFactory.getLogger("ultrahard-config")

	private val integerRanges = mapOf(
		"configVersion" to 2..100,
		"starvingAfterDays" to 0..36_500,
		"parryWindowTicks" to 0..40,
		"sunderDurationTicks" to 20..2_400,
		"sunderMaxStacks" to 1..5,
		"killDamageExperienceCap" to 1..1_000_000,
		"killDamageExperienceMilestone" to 1..1_000_000,
		"momentumDecayDelayTicks" to 20..72_000,
		"momentumKillGain" to 0..100,
		"momentumEliteKillGain" to 0..100,
		"momentumParryGain" to 0..100,
		"momentumHurtLoss" to 0..100,
		"lifestealMaximumRatioLevel" to 1..255,
		"lifestealCooldownTicks" to 0..72_000,
		"desertPyramidLifestealOneWeight" to 0..1_000_000,
		"desertPyramidLifestealTwoWeight" to 0..1_000_000,
		"desertPyramidLifestealThreeWeight" to 0..1_000_000,
		"desertPyramidNoBookWeight" to 0..1_000_000,
		"raidGroups" to 1..8,
		"eighthWavePillagers" to 0..128,
		"eighthWaveVindicators" to 0..128,
		"eighthWaveWitches" to 0..128,
		"eighthWaveEvokers" to 0..128,
		"eighthWaveRavagers" to 0..128,
		"eighthWaveLifestealBookLevel" to 1..255,
		"allianceMaxSize" to 2..16,
		"allianceBloodMoonMaxSize" to 2..24,
		"spiderTempWebDurationTicks" to 20..200,
		"undeadShelterSearchRadius" to 0..16,
		"undeadShelterSearchIntervalTicks" to 1..1_200,
		"eliteExperiencePerAffix" to 0..500,
		"bloodMoonFirstDay" to 1..365,
		"bloodMoonCycleDays" to 1..64,
		"bloodMoonKillThreshold" to 1..1_000_000,
		"bloodMoonSpawnIntervalTicks" to 10..1_200,
		"bloodMoonSpawnPerInterval" to 1..16,
		"bloodMoonMaxMobsPerPlayer" to 1..128,
	)

	private val fractionFields = setOf(
		"lifestealBaseRatio",
		"lifestealMaximumRatio",
		"eighthWaveEnchantedGoldenAppleChance",
		"sleepHealingFraction",
		"campfireHealCapFraction",
		"campfireSoulHealCapFraction",
		"goldArmorDebuffReductionPerPiece",
		"goldArmorHealingBonusPerPiece",
		"wellFedHealingBonus",
		"allianceFriendlyFireMultiplier",
		"eliteSingleChance",
		"eliteDoubleChance",
		"eliteTripleChance",
		"eliteEnchantedBookChance",
		"eliteGoldenAppleChance",
		"eliteLifestealBookChance",
	)

	fun validate(source: JsonObject, defaults: JsonObject): JsonObject {
		val result = source.deepCopy()
		for ((key, defaultValue) in defaults.entrySet()) {
			val value = result.get(key)
			if (defaultValue.isJsonPrimitive && defaultValue.asJsonPrimitive.isBoolean) {
				val validBool = value != null && value.isJsonPrimitive && value.asJsonPrimitive.isBoolean
				if (!validBool) {
					logger.warn("配置项 {} 的值 {} 无效（需为布尔值），本次使用默认值 {}。", key, value, defaultValue)
					result.add(key, defaultValue.deepCopy())
				}
				continue
			}

			val numeric = runCatching {
				if (value == null || !value.isJsonPrimitive || !value.asJsonPrimitive.isNumber) null else value.asDouble
			}.getOrNull()
			val integerRange = integerRanges[key]
			val range = when {
				integerRange != null -> integerRange.first.toDouble()..integerRange.last.toDouble()
				key in fractionFields -> 0.0..1.0
				key == "durabilityDamageMultiplier" -> 1.0..16.0
				key == "bloodMoonNightMultiplier" -> 1.0..6.0
				key == "eliteBloodMoonChanceMultiplier" -> 1.0..5.0
				key == "sleepHealingMinimum" || key == "sleepHealingMaximum" -> 0.0..1_024.0
				key == "skeletonArrowInaccuracy" -> 0.0..180.0
				key.endsWith("Speed") -> 0.01..4.0
				key.endsWith("Distance") || key.endsWith("Radius") -> 0.0..64.0
				else -> 0.0..16.0
			}
			val validInteger = integerRange == null || runCatching { value.asBigDecimal.toBigIntegerExact(); true }.getOrDefault(false)
			if (numeric == null || !numeric.isFinite() || numeric !in range || !validInteger) {
				logger.warn("配置项 {} 的值 {} 无效，允许范围 {}，本次使用默认值 {}。", key, value, range, defaultValue)
				result.add(key, defaultValue.deepCopy())
			}
		}

		// 交叉约束：睡眠治疗下限不能高于上限，否则 coerceIn 会抛出异常。
		val minSleep = result.get("sleepHealingMinimum").asDouble
		val maxSleep = result.get("sleepHealingMaximum").asDouble
		if (minSleep > maxSleep) {
			logger.warn("配置项 sleepHealingMinimum ({}) 大于 sleepHealingMaximum ({})，本次回退默认区间。", minSleep, maxSleep)
			result.add("sleepHealingMinimum", defaults.get("sleepHealingMinimum").deepCopy())
			result.add("sleepHealingMaximum", defaults.get("sleepHealingMaximum").deepCopy())
		}

		// 交叉约束：血月联盟上限不应低于常规联盟上限。
		val normalMax = result.get("allianceMaxSize").asInt
		val bloodMoonMax = result.get("allianceBloodMoonMaxSize").asInt
		if (bloodMoonMax < normalMax) {
			logger.warn("配置项 allianceBloodMoonMaxSize ({}) 小于 allianceMaxSize ({})，本次回退默认区间。", bloodMoonMax, normalMax)
			result.add("allianceMaxSize", defaults.get("allianceMaxSize").deepCopy())
			result.add("allianceBloodMoonMaxSize", defaults.get("allianceBloodMoonMaxSize").deepCopy())
		}

		// 沙漠神殿吸血奖池总权重为零时整组回退，避免空奖池抽取异常。
		val weights = listOf(
			"desertPyramidLifestealOneWeight",
			"desertPyramidLifestealTwoWeight",
			"desertPyramidLifestealThreeWeight",
			"desertPyramidNoBookWeight",
		)
		if (weights.sumOf { result.get(it).asInt } == 0) {
			weights.forEach { result.add(it, defaults.get(it).deepCopy()) }
			logger.warn("沙漠神殿吸血奖池总权重为零，本次使用默认权重。")
		}
		return result
	}
}
