package com.nanagokyuu.ultrahard.config

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.nanagokyuu.ultrahard.UltraHardMod
import com.nanagokyuu.ultrahard.core.UltraHardFeatureRegistry
import java.io.Writer
import java.nio.file.Files
import java.nio.file.Path
import net.fabricmc.loader.api.FabricLoader

/** 配置加载、版本迁移与热重载；非法字段仅在内存回退，保留原文件供排查。 */
object UltraHardConfigs {
	private val gson = GsonBuilder().setPrettyPrinting().create()
	private val path: Path by lazy { FabricLoader.getInstance().configDir.resolve("ultrahard.json") }

	@Volatile
	@get:JvmStatic
	lateinit var values: UltraHardConfig
		private set

	fun load() {
		values = if (Files.exists(path)) {
			read(path)
		} else {
			UltraHardConfig().also(::write)
		}
	}

	/** 运行期热重载配置并通知所有已注册模块。 */
	fun reload(): UltraHardConfig {
		load()
		UltraHardFeatureRegistry.onConfigReloaded()
		return values
	}

	private fun read(path: Path): UltraHardConfig {
		return try {
			val configJson = Files.newBufferedReader(path).use { reader ->
				JsonParser.parseReader(reader).asJsonObject
			}
			val defaults = gson.toJsonTree(UltraHardConfig()).asJsonObject
			var changed = migrate(configJson)
			if (addMissingDefaults(configJson, defaults)) changed = true
			if (changed) {
				Files.newBufferedWriter(path).use { writer: Writer -> gson.toJson(configJson, writer) }
			}
			gson.fromJson(UltraHardConfigValidation.validate(configJson, defaults), UltraHardConfig::class.java)
		} catch (exception: Exception) {
			UltraHardMod.LOGGER.error("Could not read {}, using defaults", path, exception)
			UltraHardConfig()
		}
	}

	internal fun migrate(configJson: JsonObject): Boolean {
		var changed = false
		val version = runCatching { configJson.get("configVersion")?.asInt }.getOrNull() ?: 0
		val retiredKeys = listOf(
			"lifestealMinimumHealing",
			"enemyDamageBaseMultiplier",
			"enemyDamageAfterIronMultiplier",
			"enemyDamageAfterDiamondMultiplier",
			"sleepHealingAmount",
			"killDamageReductionPerKill",
			"killDamageReductionMaximumKills",
			"killDamageMilestoneInterval",
			"armorDamageScaling",
			"maximumArmorDamageBonus",
			"playerAttackCapFraction",
			"playerAttackOverflowMultiplier",
			"damageCapParticleCount",
			"killDamageReductionPerExperience",
			"killDamageMinimumMultiplier",
			"zombieUnarmedYieldDistance",
			"eliteHunterRangeBonus",
			"eliteToughArmorBonus",
			"eliteEnchantedGoldenAppleChance",
			// v6 退役的旧版孤立 AI 配置项（已由怪物联盟协同 AI 取代）
			"aiUpdateIntervalTicks",
			"targetScanRadius",
			"threatPerDamage",
			"threatDecayPerSecond",
			"threatMaximum",
			"targetEquipmentPenalty",
			"targetDistancePenalty",
			"targetSwitchMargin",
			"targetLockTicks",
			"zombieCoordinationRadius",
			"zombieFlankDistance",
			"zombieFrontDistance",
			"zombieCoordinationSpeed",
			"skeletonMinimumDistance",
			"skeletonRetreatDistance",
			"skeletonRetreatSpeed",
			"witchBacklineDistance",
			"witchHealRadius",
			"witchRetreatSpeed",
		)
		for (key in retiredKeys) {
			if (configJson.remove(key) != null) changed = true
		}
		if (version < 5) {
			// 旧默认 2x 耐久平滑迁移到新的 1.5x 默认值；旧 0.0 自瞄箭矢散布迁移到 1.5f。
			if (runCatching { configJson.get("durabilityDamageMultiplier")?.asFloat }.getOrNull() == 2.0f) {
				configJson.addProperty("durabilityDamageMultiplier", 1.5f)
				changed = true
			}
			if (runCatching { configJson.get("skeletonArrowInaccuracy")?.asFloat }.getOrNull() == 0.0f) {
				configJson.addProperty("skeletonArrowInaccuracy", 1.5f)
				changed = true
			}
			// 旧默认精英概率过高（25%/5%/1%），迁移到新的平衡原型概率。
			if (runCatching { configJson.get("eliteSingleChance")?.asFloat }.getOrNull() == 0.25f) {
				configJson.addProperty("eliteSingleChance", 0.08f)
				changed = true
			}
			if (runCatching { configJson.get("eliteDoubleChance")?.asFloat }.getOrNull() == 0.05f) {
				configJson.addProperty("eliteDoubleChance", 0.02f)
				changed = true
			}
			if (runCatching { configJson.get("eliteTripleChance")?.asFloat }.getOrNull() == 0.01f) {
				configJson.addProperty("eliteTripleChance", 0.003f)
				changed = true
			}
		}
		if (version < 6) {
			configJson.addProperty("configVersion", 6)
			changed = true
		}
		return changed
	}

	private fun addMissingDefaults(configJson: JsonObject, defaults: JsonObject): Boolean {
		var changed = false
		for ((key, value) in defaults.entrySet()) {
			if (!configJson.has(key)) {
				configJson.add(key, value)
				changed = true
			}
		}
		return changed
	}

	private fun write(config: UltraHardConfig) {
		Files.createDirectories(path.parent)
		Files.newBufferedWriter(path).use { writer: Writer -> gson.toJson(config, writer) }
	}
}
