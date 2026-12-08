package com.nanagokyuu.ultrahard.loot

import com.mojang.serialization.MapCodec
import com.nanagokyuu.ultrahard.UltraHardMod
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.storage.loot.LootContext
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition

/**
 * 仅在当前世界难度为 Ultra Hard 时满足的战利品条件，
 * 避免在和平/简单/普通/困难存档的宝箱里塞入仅超困难可用的绷带与吸血附魔书。
 */
object UltraHardDifficultyLootCondition : LootItemCondition {
	val CODEC: MapCodec<UltraHardDifficultyLootCondition> = MapCodec.unit(this)

	fun register() {
		Registry.register(BuiltInRegistries.LOOT_CONDITION_TYPE, UltraHardMod.id("is_ultra_hard"), CODEC)
	}

	override fun codec(): MapCodec<out LootItemCondition> = CODEC

	override fun test(context: LootContext): Boolean = UltraHardDifficulties.isUltraHard(context.level)

	fun builder(): LootItemCondition.Builder = LootItemCondition.Builder { this }
}
