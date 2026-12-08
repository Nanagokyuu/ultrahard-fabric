package com.nanagokyuu.ultrahard.client

import com.mojang.blaze3d.platform.InputConstants
import com.nanagokyuu.ultrahard.UltraHardMod
import com.nanagokyuu.ultrahard.client.animation.ClientMobAnimationStore
import com.nanagokyuu.ultrahard.combat.CombatMath
import com.nanagokyuu.ultrahard.network.CombatExperiencePayload
import com.nanagokyuu.ultrahard.network.MobActionSyncPayload
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component

/**
 * 客户端战意与战斗磨炼 HUD 以及怪物程序化骨骼动作网络同步入口。
 * 战意 HUD 默认采用 AUTO 自动浮现模式（战意 > 0 时浮现，归零自动隐藏）；
 * 按 "=" 键在「自动 / 常驻 / 隐藏」三种模式间切换。
 */
object UltraHardClient : ClientModInitializer {
	private enum class DisplayMode(val langKey: String) {
		AUTO("hud.ultrahard.mode.auto"),
		ALWAYS("hud.ultrahard.mode.always"),
		HIDDEN("hud.ultrahard.mode.hidden");

		fun next(): DisplayMode = entries[(ordinal + 1) % entries.size]
	}

	private val togglePreview = KeyMapping(
		"key.ultrahard.toggle_experience_preview",
		InputConstants.Type.KEYSYM,
		InputConstants.KEY_EQUALS,
		KeyMapping.Category.MISC,
	)

	private var displayMode = DisplayMode.AUTO
	private var momentum = 0
	private var tier = 0
	private var experience = 0
	private var maximum = 2_000
	private var active = false

	override fun onInitializeClient() {
		KeyMappingHelper.registerKeyMapping(togglePreview)
		ClientPlayNetworking.registerGlobalReceiver(CombatExperiencePayload.TYPE) { payload, _ ->
			momentum = payload.momentum.coerceIn(0, CombatMath.MAX_MOMENTUM)
			tier = payload.tier.coerceIn(0, 5)
			experience = payload.experience.coerceAtLeast(0)
			maximum = payload.maximum.coerceAtLeast(1)
			active = payload.active
		}
		ClientPlayNetworking.registerGlobalReceiver(MobActionSyncPayload.TYPE) { payload, _ ->
			ClientMobAnimationStore.onSyncPacket(payload)
		}
		ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
			momentum = 0
			tier = 0
			experience = 0
			active = false
			ClientMobAnimationStore.clear()
		}
		ClientTickEvents.END_CLIENT_TICK.register { client ->
			while (togglePreview.consumeClick()) {
				val player = client.player
				if (player != null && client.gui.screen() == null) {
					displayMode = displayMode.next()
					player.sendOverlayMessage(Component.translatable(displayMode.langKey))
				}
			}
		}
		HudElementRegistry.attachElementAfter(
			VanillaHudElements.BOSS_BAR,
			UltraHardMod.id("combat_experience_preview"),
		) { graphics, _ -> renderPreview(graphics, Minecraft.getInstance()) }
	}

	private fun renderPreview(graphics: GuiGraphicsExtractor, client: Minecraft) {
		if (!active || client.player == null || client.gui.screen() != null) return
		val shouldShow = when (displayMode) {
			DisplayMode.HIDDEN -> false
			DisplayMode.ALWAYS -> true
			DisplayMode.AUTO -> momentum > 0
		}
		if (!shouldShow) return

		val momentumRatio = (momentum.toFloat() / CombatMath.MAX_MOMENTUM).coerceIn(0.0f, 1.0f)
		val xpRatio = (experience.toFloat() / maximum).coerceIn(0.0f, 1.0f)
		val momentumLabel = Component.translatable("hud.ultrahard.momentum", tier, momentum, CombatMath.MAX_MOMENTUM)
		val xpLabel = Component.translatable("hud.ultrahard.combat_experience", experience, maximum, (xpRatio * 100).toInt())

		val barWidth = maxOf(156, client.font.width(momentumLabel), client.font.width(xpLabel))
			.coerceAtMost(graphics.guiWidth() - 16)
		val left = 8
		val top = 8

		val barColor = when (tier) {
			5 -> 0xFFFFB830.toInt()
			4 -> 0xFFE66A2E.toInt()
			3 -> 0xFF55CC55.toInt()
			2 -> 0xFF4FB3E8.toInt()
			else -> 0xFFAAAAAA.toInt()
		}

		graphics.fill(left - 4, top - 4, left + barWidth + 4, top + 34, 0x99000000.toInt())
		graphics.text(client.font, momentumLabel, left, top, 0xFFFFFFFF.toInt())
		graphics.fill(left, top + 11, left + barWidth, top + 16, 0xFF202020.toInt())
		graphics.fill(left, top + 11, left + (barWidth * momentumRatio).toInt(), top + 16, barColor)
		graphics.text(client.font, xpLabel, left, top + 20, 0xFFCCCCCC.toInt())
	}
}
