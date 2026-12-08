package com.nanagokyuu.ultrahard.command

import com.mojang.brigadier.CommandDispatcher
import com.nanagokyuu.ultrahard.ai.alliance.AllianceManager
import com.nanagokyuu.ultrahard.bloodmoon.BloodMoon
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import com.nanagokyuu.ultrahard.elite.EliteMob
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.minecraft.server.permissions.Permissions

/** 超困难管理与调试命令（全部需权限等级 2 / OP，且支持全量本地化）。 */
object UltraHardCommands {
	fun register() {
		CommandRegistrationCallback.EVENT.register { dispatcher, _, _ ->
			register(dispatcher)
		}
	}

	private fun register(dispatcher: CommandDispatcher<CommandSourceStack>) {
		dispatcher.register(
			Commands.literal("ultrahard")
				.requires { source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) }
				.then(
					Commands.literal("reload").executes { context ->
						UltraHardConfigs.reload()
						context.source.sendSuccess({ Component.translatable("command.ultrahard.reloaded") }, true)
						1
					},
				)
				.then(
					Commands.literal("status").executes { context ->
						val overworld = context.source.server.overworld()
						val isUltra = UltraHardDifficulties.isUltraHard(overworld)
						val activeBloodMoon = BloodMoon.isBloodMoon(overworld)
						val daysUntil = BloodMoon.daysUntilNext(overworld)
						val elites = EliteMob.activeEliteCount(overworld)
						context.source.sendSuccess(
							{
								Component.translatable(
									"command.ultrahard.status",
									overworld.difficulty.displayName,
									if (activeBloodMoon) Component.translatable("command.ultrahard.bloodmoon.active")
									else Component.translatable("command.ultrahard.bloodmoon.countdown", daysUntil),
									elites,
								)
							},
							false,
						)
						if (isUltra) 1 else 0
					},
				)
				.then(
					Commands.literal("alliance")
						.then(Commands.literal("status").executes { context ->
							val level = context.source.level
							val (alliances, members) = AllianceManager.summary(level)
							context.source.sendSuccess(
								{
									Component.translatable(
										"command.ultrahard.alliance.status",
										alliances,
										members,
										if (AllianceManager.debugOverlayEnabled) Component.translatable("command.ultrahard.alliance.debug_on")
										else Component.translatable("command.ultrahard.alliance.debug_off"),
									)
								},
								false,
							)
							alliances
						})
						.then(Commands.literal("debug").executes { context ->
							val enabled = AllianceManager.toggleDebugOverlay(context.source.server)
							context.source.sendSuccess(
								{
									Component.translatable(
										if (enabled) "command.ultrahard.alliance.debug_enabled"
										else "command.ultrahard.alliance.debug_disabled",
									)
								},
								true,
							)
							if (enabled) 1 else 0
						}),
				)
				.then(
					Commands.literal("bloodmoon")
						.then(Commands.literal("start").executes { context ->
							val level = context.source.server.overworld()
							BloodMoon.startDebug(level)
							context.source.sendSuccess({ Component.translatable("command.ultrahard.bloodmoon.started") }, true)
							1
						})
						.then(Commands.literal("stop").executes { context ->
							BloodMoon.stopDebug(context.source.server.overworld())
							context.source.sendSuccess({ Component.translatable("command.ultrahard.bloodmoon.stopped") }, true)
							1
						})
						.then(Commands.literal("status").executes { context ->
							val overworld = context.source.server.overworld()
							val active = BloodMoon.isBloodMoon(overworld)
							val daysUntil = BloodMoon.daysUntilNext(overworld)
							context.source.sendSuccess(
								{
									if (active) Component.translatable("command.ultrahard.bloodmoon.status_active")
									else Component.translatable("command.ultrahard.bloodmoon.status_inactive", daysUntil)
								},
								false,
							)
							if (active) 1 else 0
						}),
				),
		)
	}
}
