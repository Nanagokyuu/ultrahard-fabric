package com.nanagokyuu.ultrahard.network

import com.nanagokyuu.ultrahard.UltraHardMod
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier

/**
 * 服务端向客户端同步当前「战意」值、档位、本命累计战斗经验及激活状态。
 */
data class CombatExperiencePayload(
	val momentum: Int,
	val tier: Int,
	val experience: Int,
	val maximum: Int,
	val active: Boolean,
) : CustomPacketPayload {
	override fun type(): CustomPacketPayload.Type<CombatExperiencePayload> = TYPE

	companion object {
		val TYPE: CustomPacketPayload.Type<CombatExperiencePayload> =
			CustomPacketPayload.Type(Identifier.fromNamespaceAndPath(UltraHardMod.MOD_ID, "combat_experience"))

		val CODEC: StreamCodec<RegistryFriendlyByteBuf, CombatExperiencePayload> =
			StreamCodec.composite(
				ByteBufCodecs.VAR_INT, CombatExperiencePayload::momentum,
				ByteBufCodecs.VAR_INT, CombatExperiencePayload::tier,
				ByteBufCodecs.VAR_INT, CombatExperiencePayload::experience,
				ByteBufCodecs.VAR_INT, CombatExperiencePayload::maximum,
				ByteBufCodecs.BOOL, CombatExperiencePayload::active,
				::CombatExperiencePayload,
			)
	}
}
