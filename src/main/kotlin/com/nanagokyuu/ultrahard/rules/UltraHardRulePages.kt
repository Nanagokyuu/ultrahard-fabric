package com.nanagokyuu.ultrahard.rules

import com.nanagokyuu.ultrahard.config.UltraHardConfig
import java.math.BigDecimal
import net.minecraft.network.chat.Component
import net.minecraft.server.network.Filterable

/**
 * 精简为 6 页高信息密度的《超困难生存手册》，全部采用本地化键，取代旧版 35 页冗长说明书。
 */
internal object UltraHardRulePages {
	fun create(config: UltraHardConfig): List<Filterable<Component>> = listOf(
		translatablePage(
			"book.ultrahard.page1.title",
			Component.translatable(
				"book.ultrahard.page1.body",
				number(config.hungerExhaustionMultiplier),
				number(config.durabilityDamageMultiplier),
			),
		),
		translatablePage(
			"book.ultrahard.page2.title",
			Component.translatable(
				"book.ultrahard.page2.body",
				percent(config.goldArmorDebuffReductionPerPiece),
				percent(config.goldArmorHealingBonusPerPiece),
			),
		),
		translatablePage(
			"book.ultrahard.page3.title",
			Component.translatable(
				"book.ultrahard.page3.body",
				percent(config.campfireHealCapFraction),
				percent(config.campfireSoulHealCapFraction),
			),
		),
		translatablePage(
			"book.ultrahard.page4.title",
			Component.translatable("book.ultrahard.page4.body"),
		),
		translatablePage(
			"book.ultrahard.page5.title",
			Component.translatable(
				"book.ultrahard.page5.body",
				config.bloodMoonFirstDay,
				config.bloodMoonCycleDays,
				config.bloodMoonKillThreshold,
			),
		),
		translatablePage(
			"book.ultrahard.page6.title",
			Component.translatable(
				"book.ultrahard.page6.body",
				config.raidGroups,
				config.eighthWaveLifestealBookLevel,
			),
		),
		translatablePage(
			"book.ultrahard.page7.title",
			Component.translatable("book.ultrahard.page7.body"),
		),
	)

	private fun translatablePage(titleKey: String, body: Component): Filterable<Component> {
		val combined = Component.empty()
			.append(Component.translatable(titleKey).withStyle(net.minecraft.ChatFormatting.BOLD))
			.append(Component.literal("\n\n"))
			.append(body)
		return Filterable.passThrough(combined)
	}

	private fun number(value: Number): String = BigDecimal(value.toString()).stripTrailingZeros().toPlainString()
	private fun percent(value: Float): String = BigDecimal(value.toString()).multiply(BigDecimal(100)).stripTrailingZeros().toPlainString()
}
