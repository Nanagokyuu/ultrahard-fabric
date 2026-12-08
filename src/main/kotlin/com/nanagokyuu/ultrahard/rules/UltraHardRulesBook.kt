package com.nanagokyuu.ultrahard.rules

import com.nanagokyuu.ultrahard.UltraHardPlayerState
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import net.minecraft.core.component.DataComponents
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.Filterable
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.WrittenBookContent

/** 首次进入 Ultra Hard 世界时向玩家发放精简版《超困难生存手册》。 */
object UltraHardRulesBook {
	fun giveTo(player: ServerPlayer) {
		if (!UltraHardDifficulties.isUltraHard(player.level())) return
		val state = player as UltraHardPlayerState
		if (state.ultrahardHasReceivedRulesBook()) return
		val config = UltraHardConfigs.values

		val book = ItemStack(Items.WRITTEN_BOOK)
		book.set(
			DataComponents.WRITTEN_BOOK_CONTENT,
			WrittenBookContent(
				Filterable.passThrough("Ultra Hard"),
				"Ultra Hard",
				0,
				UltraHardRulePages.create(config),
				false,
			),
		)
		if (!player.inventory.add(book)) {
			player.drop(book, false)
		}
		state.ultrahardSetReceivedRulesBook(true)
	}
}
