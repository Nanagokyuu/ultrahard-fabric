package com.nanagokyuu.ultrahard.network

import com.nanagokyuu.ultrahard.UltraHardMod
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier

/**
 * 服务端向附近客户端同步怪物动作与指挥官标识的极轻量数据包（仅状态切换时下发，约 12 字节）。
 */
data class MobActionSyncPayload(
	val entityId: Int,
	val actionId: Int,
	val durationTicks: Int,
	val isCommander: Boolean,
) : CustomPacketPayload {
	override fun type(): CustomPacketPayload.Type<MobActionSyncPayload> = TYPE

	companion object {
		val TYPE: CustomPacketPayload.Type<MobActionSyncPayload> =
			CustomPacketPayload.Type(Identifier.fromNamespaceAndPath(UltraHardMod.MOD_ID, "mob_action_sync"))

		val CODEC: StreamCodec<RegistryFriendlyByteBuf, MobActionSyncPayload> =
			StreamCodec.composite(
				ByteBufCodecs.VAR_INT, MobActionSyncPayload::entityId,
				ByteBufCodecs.VAR_INT, MobActionSyncPayload::actionId,
				ByteBufCodecs.VAR_INT, MobActionSyncPayload::durationTicks,
				ByteBufCodecs.BOOL, MobActionSyncPayload::isCommander,
				::MobActionSyncPayload,
			)
	}
}
