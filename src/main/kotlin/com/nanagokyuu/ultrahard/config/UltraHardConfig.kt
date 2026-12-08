package com.nanagokyuu.ultrahard.config

/**
 * 服务端玩法数值。首次运行会在 config/ultrahard.json 写出完整配置；
 * 修改后可通过 /ultrahard reload 热重载或重启生效。
 */
data class UltraHardConfig(
	// 配置版本号（v6：引入怪物联盟协同指挥 AI、友伤 80% 减免、人梯跃墙、临时蛛网与破阵开关）
	val configVersion: Int = 6,

	// 饥饿与耐久
	val hungerExhaustionMultiplier: Float = 1.25f,
	val starvingExhaustionMultiplier: Float = 1.75f,
	val starvingAfterDays: Int = 2,
	// 浮点数耐久消耗倍率：默认 1.5x（整数 + 小数概率折算）；金制工具与金制护甲豁免。
	val durabilityDamageMultiplier: Float = 1.5f,
	val mobArmorSpawnMultiplier: Float = 1.5f,

	// 破甲、精准招架与金甲神圣净化
	val parryWindowTicks: Int = 6,
	val sunderDurationTicks: Int = 120,
	val sunderMaxStacks: Int = 3,
	val goldArmorDebuffReductionPerPiece: Float = 0.15f,
	val goldArmorHealingBonusPerPiece: Float = 0.08f,
	val wellFedHealingBonus: Float = 0.25f,

	// 睡眠恢复与营火休整
	val sleepHealingFraction: Float = 0.4f,
	val sleepHealingMinimum: Float = 6.0f,
	val sleepHealingMaximum: Float = 12.0f,
	val campfireHealRadius: Double = 5.0,
	val campfireSoulHealRadius: Double = 6.0,
	val campfireHostileCheckRadius: Double = 12.0,
	val campfireHealCapFraction: Float = 0.6f,
	val campfireSoulHealCapFraction: Float = 0.7f,

	// 战意与本命战斗磨炼
	val killDamageExperienceCap: Int = 2_000,
	val killDamageExperienceMilestone: Int = 200,
	val momentumDecayDelayTicks: Int = 300,
	val momentumKillGain: Int = 10,
	val momentumEliteKillGain: Int = 25,
	val momentumParryGain: Int = 15,
	val momentumHurtLoss: Int = 12,

	// 吸血附魔（宝藏限定）
	val lifestealBaseRatio: Float = 0.1f,
	val lifestealMaximumRatioLevel: Int = 9,
	val lifestealMaximumRatio: Float = 1.0f,
	val lifestealCooldownTicks: Int = 20,
	val desertPyramidLifestealOneWeight: Int = 5,
	val desertPyramidLifestealTwoWeight: Int = 4,
	val desertPyramidLifestealThreeWeight: Int = 3,
	val desertPyramidNoBookWeight: Int = 88,

	// 八波袭击
	val raidGroups: Int = 8,
	val eighthWavePillagers: Int = 4,
	val eighthWaveVindicators: Int = 4,
	val eighthWaveWitches: Int = 2,
	val eighthWaveEvokers: Int = 2,
	val eighthWaveRavagers: Int = 3,
	val eighthWaveLifestealBookLevel: Int = 3,
	val eighthWaveEnchantedGoldenAppleChance: Float = 0.5f,

	// 怪物联盟与协同战术 AI 参数
	val allianceMaxSize: Int = 6,
	val allianceBloodMoonMaxSize: Int = 8,
	val allianceFormRadius: Double = 20.0,
	// 同盟内部友伤倍率（默认 0.2f = 减免 80% 友伤；孤立骷髅射死苦力怕刷唱片保持原版）
	val allianceFriendlyFireMultiplier: Float = 0.2f,
	val zombiePillarBoostEnabled: Boolean = true,
	val spiderWebSpitEnabled: Boolean = true,
	val spiderTempWebDurationTicks: Int = 80,
	// 默认 false：苦力怕掩体破阵发射非破坏性震荡气浪，不炸玩家建筑；设为 true 可开启真爆破破墙。
	val creeperSiegeBreachBlocks: Boolean = false,
	val hostileRetaliationSuppressionRadius: Double = 32.0,
	// 默认 1.5f（较原版困难 2.0f 更精准，但不再 0.0 自瞄）
	val skeletonArrowInaccuracy: Float = 1.5f,
	val undeadShelterSearchRadius: Int = 6,
	val undeadShelterSearchIntervalTicks: Int = 20,
	val undeadShelterSpeed: Double = 1.1,

	// 精英原型参数
	val eliteSingleChance: Float = 0.08f,
	val eliteDoubleChance: Float = 0.02f,
	val eliteTripleChance: Float = 0.003f,
	val eliteBloodMoonChanceMultiplier: Float = 1.8f,
	val eliteExperiencePerAffix: Int = 25,
	val eliteEnchantedBookChance: Float = 0.25f,
	val eliteGoldenAppleChance: Float = 0.12f,
	val eliteLifestealBookChance: Float = 0.04f,

	// 血月周期与生态上限（默认第 8 夜首次触发，允许睡眠回血但不可跳夜）
	val bloodMoonFirstDay: Int = 8,
	val bloodMoonCycleDays: Int = 8,
	val bloodMoonNightMultiplier: Float = 3.0f,
	val bloodMoonKillThreshold: Int = 20,
	val bloodMoonSpawnIntervalTicks: Int = 60,
	val bloodMoonSpawnPerInterval: Int = 2,
	val bloodMoonMaxMobsPerPlayer: Int = 18,
)
