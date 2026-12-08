package com.nanagokyuu.ultrahard.bloodmoon

import com.nanagokyuu.ultrahard.UltraHardMod
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import com.nanagokyuu.ultrahard.nightlord.NightLord
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerBossEvent
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.BossEvent
import net.minecraft.world.clock.WorldClocks
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import net.minecraft.world.level.levelgen.Heightmap

/**
 * 血月事件的服务端状态机（重构版）：
 * 1. 开局第 0～7 天安全保护期，默认第 8 夜首次降临（周期可配）；
 * 2. 血月允许入睡结算每日睡眠治疗，但不能跳过血月夜（由 ServerLevelSleepMixin 配合）；
 * 3. 单玩家附近严格限制血月亡灵上限（默认 18 只）、校验双格净空与稳固地面，移除违和的凋灵骷髅与贴地幻翼；
 * 4. 配备猩红 BossBar 实时展示血月进程，全部提示走翻译键，关服自动清理状态表。
 */
object BloodMoon {
	private const val BLOOD_MOON_MOB_TAG = "ultrahard_bloodmoon_mob"

	private val states = HashMap<ServerLevel, BloodMoonSavedState>()
	private val appliedClockRates = HashMap<ServerLevel, Float>()
	private val bossBars = HashMap<ServerLevel, ServerBossEvent>()
	private val lastWarningDays = HashMap<ServerLevel, MutableSet<Long>>()

	// 符合主世界生态的亡灵梯队（移除了违和的下界凋灵骷髅与贴地幻翼）
	private val undeadIds = listOf(
		"zombie", "zombie", "zombie_villager", "husk", "skeleton", "skeleton", "stray", "bogged",
	)

	fun register() {
		ServerLivingEntityEvents.AFTER_DEATH.register { entity, source ->
			recordKill(entity, source.entity ?: source.directEntity)
		}
		ServerTickEvents.START_SERVER_TICK.register { server ->
			val level = server.overworld()
			if (!UltraHardDifficulties.isUltraHard(level)) {
				resetClockRate(server, level)
				clearBossBar(level)
				return@register
			}
			tick(level, server)
		}
	}

	fun onPlayerJoin(player: ServerPlayer) {
		deliverPendingReward(player)
	}

	fun startDebug(level: ServerLevel) {
		val server = level.server
		val config = UltraHardConfigs.values
		val currentTime = level.overworldClockTime
		val currentDay = Math.floorDiv(currentTime, BloodMoonSchedule.DAY_TICKS)
		val bloodMoonDay = BloodMoonSchedule.nextBloodMoonDay(currentDay, config.bloodMoonFirstDay, config.bloodMoonCycleDays)
		setClockTime(server, level, bloodMoonDay * BloodMoonSchedule.DAY_TICKS + BloodMoonSchedule.NIGHT_START)
		state(level).resetForDay(bloodMoonDay)
	}

	fun stopDebug(level: ServerLevel) {
		val server = level.server
		val time = level.overworldClockTime
		val day = Math.floorDiv(time, BloodMoonSchedule.DAY_TICKS)
		setClockTime(server, level, (day + 1) * BloodMoonSchedule.DAY_TICKS)
		val state = state(level)
		state.started = false
		state.endedNaturally = true
		state.skipped = true
		state.setDirty()
		resetClockRate(server, level)
		clearBossBar(level)
	}

	@JvmStatic
	fun isBloodMoon(level: Level): Boolean {
		if (level.dimension() != Level.OVERWORLD) return false
		val config = UltraHardConfigs.values
		val time = level.overworldClockTime
		val day = Math.floorDiv(time, BloodMoonSchedule.DAY_TICKS)
		val timeOfDay = Math.floorMod(time, BloodMoonSchedule.DAY_TICKS)
		return BloodMoonSchedule.isBloodMoonDay(day, config.bloodMoonFirstDay, config.bloodMoonCycleDays) &&
			timeOfDay in BloodMoonSchedule.NIGHT_START until BloodMoonSchedule.NIGHT_END
	}

	fun daysUntilNext(level: ServerLevel): Long {
		val config = UltraHardConfigs.values
		val day = Math.floorDiv(level.overworldClockTime, BloodMoonSchedule.DAY_TICKS)
		return BloodMoonSchedule.daysUntilNextBloodMoon(day, config.bloodMoonFirstDay, config.bloodMoonCycleDays)
	}

	private fun state(level: ServerLevel): BloodMoonSavedState =
		states.getOrPut(level) { BloodMoonSavedState.get(level) }

	private fun tick(level: ServerLevel, server: MinecraftServer) {
		val config = UltraHardConfigs.values
		val time = level.overworldClockTime
		val day = Math.floorDiv(time, BloodMoonSchedule.DAY_TICKS)
		val timeOfDay = Math.floorMod(time, BloodMoonSchedule.DAY_TICKS)
		val state = state(level)
		NightLord.clearFinishedDays(day)

		warnBeforeBloodMoon(level, day, timeOfDay)
		if (!BloodMoonSchedule.isBloodMoonDay(day, config.bloodMoonFirstDay, config.bloodMoonCycleDays)) {
			if (state.started && !state.endedNaturally) state.skipped = true
			if (state.started || state.bloodMoonDay != Long.MIN_VALUE) {
				state.started = false
				state.bloodMoonDay = Long.MIN_VALUE
				state.setDirty()
			}
			resetClockRate(server, level)
			clearBossBar(level)
			return
		}

		if (state.bloodMoonDay != day) {
			state.resetForDay(day)
		}

		if (timeOfDay in BloodMoonSchedule.NIGHT_START until BloodMoonSchedule.NIGHT_END) {
			if (!state.started) {
				state.started = true
				state.setDirty()
				announce(level, Component.translatable("message.ultrahard.blood_moon_started").withStyle(ChatFormatting.DARK_RED))
			}
			val safeMult = config.bloodMoonNightMultiplier.coerceIn(1.0f, 6.0f)
			setClockRate(server, level, 1.0f / safeMult)
			updateBossBar(level, state, timeOfDay)
			if (level.gameTime % config.bloodMoonSpawnIntervalTicks == 0L) {
				spawnUndeadTide(level)
			}
		} else {
			clearBossBar(level)
			if (state.started && timeOfDay >= BloodMoonSchedule.NIGHT_END && !state.endedNaturally) {
				// 仅在自然结束结算那一刻检查夜之主预留钩子，避免 23000～24000 tick 内每 tick 扫描全图实体。
				if (NightLord.isPresent(level)) {
					setClockRate(server, level, 0.0f)
					return
				}
				state.endedNaturally = true
				state.setDirty()
				resetClockRate(server, level)
				finishRewards(level, state)
				announce(level, Component.translatable("message.ultrahard.blood_moon_ended").withStyle(ChatFormatting.GRAY))
			} else if (state.started && timeOfDay < BloodMoonSchedule.NIGHT_START && state.bloodMoonDay == day) {
				state.skipped = true
				state.setDirty()
			}
		}
	}

	private fun updateBossBar(level: ServerLevel, state: BloodMoonSavedState, timeOfDay: Long) {
		val bar = bossBars.getOrPut(level) {
			ServerBossEvent(
				java.util.UUID.randomUUID(),
				Component.translatable("bossbar.ultrahard.blood_moon", 0, UltraHardConfigs.values.bloodMoonKillThreshold),
				BossEvent.BossBarColor.RED,
				BossEvent.BossBarOverlay.NOTCHED_10,
			).also { it.setDarkenScreen(true) }
		}
		bar.progress = BloodMoonSchedule.nightRemainingProgress(timeOfDay)
		val maxKills = state.kills.values.maxOrNull() ?: 0
		bar.name = Component.translatable(
			"bossbar.ultrahard.blood_moon",
			maxKills,
			UltraHardConfigs.values.bloodMoonKillThreshold,
		)
		val onlineOverworld = level.players().toSet()
		for (player in onlineOverworld) {
			if (!bar.players.contains(player)) bar.addPlayer(player)
		}
		for (existing in bar.players.toList()) {
			if (existing !in onlineOverworld) bar.removePlayer(existing)
		}
	}

	private fun clearBossBar(level: ServerLevel) {
		bossBars.remove(level)?.removeAllPlayers()
	}

	private fun warnBeforeBloodMoon(level: ServerLevel, day: Long, timeOfDay: Long) {
		if (timeOfDay !in BloodMoonSchedule.NIGHT_START until BloodMoonSchedule.NIGHT_END) return
		val config = UltraHardConfigs.values
		val daysUntil = BloodMoonSchedule.daysUntilNextBloodMoon(day, config.bloodMoonFirstDay, config.bloodMoonCycleDays)
		val warned = lastWarningDays.getOrPut(level) { HashSet() }
		if (daysUntil in 1..2 && warned.add(day)) {
			announce(level, Component.translatable("message.ultrahard.blood_moon_warning", daysUntil).withStyle(ChatFormatting.RED))
		}
	}

	private fun setClockRate(server: MinecraftServer, level: ServerLevel, rate: Float) {
		if (appliedClockRates[level] == rate) return
		val holder = server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD)
		level.clockManager().setRate(holder, rate)
		appliedClockRates[level] = rate
	}

	private fun setClockTime(server: MinecraftServer, level: ServerLevel, time: Long) {
		val holder = server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD)
		level.clockManager().setTotalTicks(holder, time)
		appliedClockRates.remove(level)
	}

	private fun resetClockRate(server: MinecraftServer, level: ServerLevel) {
		setClockRate(server, level, 1.0f)
	}

	private fun spawnUndeadTide(level: ServerLevel) {
		val players = level.players().filter { !it.isCreative && !it.isSpectator && it.isAlive }
		if (players.isEmpty()) return
		val config = UltraHardConfigs.values
		val typeRegistry = level.registryAccess().lookupOrThrow(Registries.ENTITY_TYPE)
		val random = level.random

		for (player in players) {
			val activeNearby = level.getEntities(player, player.boundingBox.inflate(32.0)) {
				it is Mob && it.isAlive && it.entityTags().contains(BLOOD_MOON_MOB_TAG)
			}.size
			val allowed = BloodMoonSchedule.allowedSpawnsForPlayer(
				activeNearby,
				config.bloodMoonMaxMobsPerPlayer,
				config.bloodMoonSpawnPerInterval,
			)
			if (allowed <= 0) continue

			repeat(allowed) {
				val angle = random.nextDouble() * Math.PI * 2.0
				val distance = 12 + random.nextInt(12)
				val x = player.blockPosition().x + (kotlin.math.cos(angle) * distance).toInt()
				val z = player.blockPosition().z + (kotlin.math.sin(angle) * distance).toInt()
				val y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
				val pos = BlockPos(x, y, z)
				// 避免玩家在深层地底挖矿时，持续向头顶 40 格以上的地表堆怪。
				if (kotlin.math.abs(y - player.blockPosition().y) > 24) return@repeat
				val id = undeadIds[random.nextInt(undeadIds.size)]
				val key = ResourceKey.create(Registries.ENTITY_TYPE, Identifier.withDefaultNamespace(id))
				val type = typeRegistry.getOrThrow(key).value()
				if (canSpawnNear(level, player, pos, type)) {
					val spawned = type.spawn(level, pos, EntitySpawnReason.EVENT)
					spawned?.addTag(BLOOD_MOON_MOB_TAG)
				}
			}
		}
	}

	private fun canSpawnNear(level: ServerLevel, player: ServerPlayer, pos: BlockPos, type: EntityType<*>): Boolean {
		if (player.blockPosition().distSqr(pos) < 100.0) return false
		if (!level.isLoaded(pos) || !level.isInWorldBounds(pos)) return false
		if (!level.getBlockState(pos).isAir || !level.getBlockState(pos.above()).isAir) return false
		if (!level.getFluidState(pos).isEmpty) return false
		if (!level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) return false
		return type.canSpawn(level)
	}

	private fun recordKill(entity: LivingEntity, killerEntity: Entity?) {
		val level = entity.level() as? ServerLevel ?: return
		if (!isBloodMoon(level) || level.dimension() != Level.OVERWORLD || isBoss(entity) || !isHostile(entity)) return
		val player = killerEntity as? ServerPlayer
			?: (killerEntity as? Projectile)?.owner as? ServerPlayer
			?: return
		val state = state(level)
		state.kills[player.uuid] = (state.kills[player.uuid] ?: 0) + 1
		state.setDirty()
	}

	private fun finishRewards(level: ServerLevel, state: BloodMoonSavedState) {
		if (state.skipped) return
		val threshold = UltraHardConfigs.values.bloodMoonKillThreshold
		for ((uuid, kills) in state.kills) {
			if (kills < threshold) continue
			val player = level.server.playerList.getPlayer(uuid)
			if (player == null) {
				state.pendingRewards[uuid] = (state.pendingRewards[uuid] ?: 0) + 1
				state.setDirty()
				continue
			}
			giveReward(player, level, kills)
		}
	}

	private fun deliverPendingReward(player: ServerPlayer) {
		val overworld = player.level().server.overworld()
		if (!UltraHardDifficulties.isUltraHard(overworld)) return
		val state = state(overworld)
		val count = state.pendingRewards.remove(player.uuid) ?: return
		state.setDirty()
		repeat(count) { giveReward(player, overworld, UltraHardConfigs.values.bloodMoonKillThreshold) }
	}

	private fun giveReward(player: ServerPlayer, level: ServerLevel, kills: Int) {
		val reward = if (level.random.nextFloat() < 0.25f) {
			UltraHardMod.createLifestealBook(level, if (kills >= UltraHardConfigs.values.bloodMoonKillThreshold * 2) 2 else 1)
		} else {
			randomEnchantedBook(level) ?: return
		}
		if (!player.inventory.add(reward)) player.drop(reward, false)
		player.sendSystemMessage(Component.translatable("message.ultrahard.blood_moon_reward", kills).withStyle(ChatFormatting.GOLD))
	}

	private fun randomEnchantedBook(level: ServerLevel): ItemStack? {
		val holder = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getRandom(level.random).orElse(null) ?: return null
		val enchantment = holder.value()
		return ItemStack(Items.ENCHANTED_BOOK).also {
			it.enchant(holder, level.random.nextInt(enchantment.minLevel, enchantment.maxLevel + 1))
		}
	}

	private fun announce(level: ServerLevel, message: Component) {
		level.players().forEach { it.sendSystemMessage(message) }
	}

	fun clearAll() {
		bossBars.values.forEach { it.removeAllPlayers() }
		bossBars.clear()
		states.clear()
		appliedClockRates.clear()
		lastWarningDays.clear()
	}

	private fun isHostile(entity: Entity): Boolean = entity is Enemy || entity is Monster
	private fun isBoss(entity: Entity): Boolean =
		entity is net.minecraft.world.entity.boss.enderdragon.EnderDragon ||
			entity is net.minecraft.world.entity.boss.wither.WitherBoss ||
			entity is net.minecraft.world.entity.monster.warden.Warden
}
