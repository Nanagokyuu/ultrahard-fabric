package com.nanagokyuu.ultrahard

import com.nanagokyuu.ultrahard.ai.alliance.AllianceManager
import com.nanagokyuu.ultrahard.ai.executor.TemporaryBlockManager
import com.nanagokyuu.ultrahard.ai.executor.WebProjectileManager
import com.nanagokyuu.ultrahard.bloodmoon.BloodMoon
import com.nanagokyuu.ultrahard.combat.UltraHardCombatEffects
import com.nanagokyuu.ultrahard.command.UltraHardCommands
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.core.UltraHardFeature
import com.nanagokyuu.ultrahard.core.UltraHardFeatureRegistry
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import com.nanagokyuu.ultrahard.elite.EliteMob
import com.nanagokyuu.ultrahard.enchantment.UltraHardEnchantments
import com.nanagokyuu.ultrahard.equipment.UltraHardEquipment
import com.nanagokyuu.ultrahard.events.UltraHardEvents
import com.nanagokyuu.ultrahard.events.UltraHardKillStreak
import com.nanagokyuu.ultrahard.loot.UltraHardDifficultyLootCondition
import com.nanagokyuu.ultrahard.network.CombatExperiencePayload
import com.nanagokyuu.ultrahard.network.MobActionSyncPayload
import com.nanagokyuu.ultrahard.raid.UltraHardRaidContribution
import com.nanagokyuu.ultrahard.raid.UltraHardRaidRewards
import com.nanagokyuu.ultrahard.recovery.UltraHardRecovery
import com.nanagokyuu.ultrahard.recovery.UltraHardRecoveryItems
import com.nanagokyuu.ultrahard.rules.UltraHardRulesBook
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.loot.v3.LootTableEvents
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.storage.loot.BuiltInLootTables
import net.minecraft.world.level.storage.loot.LootPool
import net.minecraft.world.level.storage.loot.entries.EmptyLootItem
import net.minecraft.world.level.storage.loot.entries.LootItem
import net.minecraft.world.level.storage.loot.entries.LootPoolSingletonContainer
import net.minecraft.world.level.storage.loot.functions.SetEnchantmentsFunction
import net.minecraft.world.level.storage.loot.providers.number.ConstantValue
import org.slf4j.LoggerFactory

/**
 * 模组初始化入口：通过 [UltraHardFeatureRegistry] 统一装配所有子系统，
 * 集中绑定玩家登录同步与关服清理钩子，避免遗漏注册或单人换存档内存泄漏。
 */
object UltraHardMod : ModInitializer {
	const val MOD_ID = "ultrahard"
	val LOGGER = LoggerFactory.getLogger(MOD_ID)

	override fun onInitialize() {
		PayloadTypeRegistry.clientboundPlay().register(CombatExperiencePayload.TYPE, CombatExperiencePayload.CODEC)
		PayloadTypeRegistry.clientboundPlay().register(MobActionSyncPayload.TYPE, MobActionSyncPayload.CODEC)
		UltraHardConfigs.load()
		UltraHardDifficultyLootCondition.register()
		UltraHardCombatEffects.register()
		val ultra = UltraHardDifficulties.ULTRAHARD

		UltraHardFeatureRegistry.registerAll(
			object : UltraHardFeature {
				override val id = "recovery"
				override fun register() {
					UltraHardRecoveryItems.register()
					UltraHardRecovery.register()
				}
				override fun onPlayerJoin(player: ServerPlayer) = UltraHardRecovery.syncSoupCooldown(player)
			},
			object : UltraHardFeature {
				override val id = "combat_and_survival"
				override fun register() = UltraHardEvents.register()
				override fun onPlayerJoin(player: ServerPlayer) {
					UltraHardKillStreak.syncCombatExperience(player)
					UltraHardRulesBook.giveTo(player)
				}
				override fun onServerStopping(server: MinecraftServer) {
					UltraHardEvents.clearAll()
					UltraHardEquipment.clearCache()
				}
			},
			object : UltraHardFeature {
				override val id = "alliance"
				override fun register() {
					AllianceManager.register()
					ServerTickEvents.END_SERVER_TICK.register { server ->
						TemporaryBlockManager.tick(server)
						WebProjectileManager.tick(server)
					}
				}
				override fun onServerStopping(server: MinecraftServer) = UltraHardAi.clearAll()
			},
			object : UltraHardFeature {
				override val id = "elite"
				override fun register() = EliteMob.register()
				override fun onServerStopping(server: MinecraftServer) = EliteMob.clearAll()
			},
			object : UltraHardFeature {
				override val id = "blood_moon"
				override fun register() = BloodMoon.register()
				override fun onPlayerJoin(player: ServerPlayer) = BloodMoon.onPlayerJoin(player)
				override fun onServerStopping(server: MinecraftServer) = BloodMoon.clearAll()
			},
			object : UltraHardFeature {
				override val id = "raid"
				override fun register() {}
				override fun onPlayerJoin(player: ServerPlayer) = UltraHardRaidRewards.deliver(player)
				override fun onServerStopping(server: MinecraftServer) = UltraHardRaidContribution.clearAll()
			},
			object : UltraHardFeature {
				override val id = "commands"
				override fun register() = UltraHardCommands.register()
			},
		)

		ServerPlayerEvents.JOIN.register { player ->
			UltraHardFeatureRegistry.onPlayerJoin(player)
		}
		ServerPlayerEvents.COPY_FROM.register { oldPlayer, newPlayer, _ ->
			UltraHardEvents.copyPlayerState(oldPlayer, newPlayer)
		}
		ServerLifecycleEvents.SERVER_STOPPING.register { server ->
			UltraHardFeatureRegistry.onServerStopping(server)
		}

		registerLootTableChanges()
		LOGGER.info(
			"Ultra Hard initialized as Difficulty.{} (id={}, key={}) with features {}",
			ultra.name,
			ultra.id,
			ultra.serializedName,
			UltraHardFeatureRegistry.registeredIds(),
		)
	}

	private fun registerLootTableChanges() {
		LootTableEvents.MODIFY.register { key, table, source, lookup ->
			if (key != BuiltInLootTables.DESERT_PYRAMID || !source.isBuiltin) return@register

			val enchantment = lookup.lookupOrThrow(Registries.ENCHANTMENT)
				.getOrThrow(UltraHardEnchantments.LIFESTEAL)
			val pool = LootPool.lootPool()
				.setRolls(ConstantValue.exactly(1.0f))
				.`when`(UltraHardDifficultyLootCondition.builder())
			val config = UltraHardConfigs.values
			pool.add(enchantedBook(enchantment, 1, config.desertPyramidLifestealOneWeight))
			pool.add(enchantedBook(enchantment, 2, config.desertPyramidLifestealTwoWeight))
			pool.add(enchantedBook(enchantment, 3, config.desertPyramidLifestealThreeWeight))
			pool.add(EmptyLootItem.emptyItem().setWeight(config.desertPyramidNoBookWeight))
			table.withPool(pool)
		}
	}

	@JvmStatic
	fun createLifestealBook(level: ServerLevel, levelValue: Int): ItemStack {
		val enchantment = level.registryAccess()
			.lookupOrThrow(Registries.ENCHANTMENT)
			.getOrThrow(UltraHardEnchantments.LIFESTEAL)
		return ItemStack(Items.ENCHANTED_BOOK).also { it.enchant(enchantment, levelValue) }
	}

	private fun enchantedBook(
		enchantment: net.minecraft.core.Holder<net.minecraft.world.item.enchantment.Enchantment>,
		level: Int,
		weight: Int,
	): LootPoolSingletonContainer.Builder<*> {
		val entry = LootItem.lootTableItem(Items.ENCHANTED_BOOK).setWeight(weight)
		entry.apply(
			SetEnchantmentsFunction.Builder()
				.withEnchantment(enchantment, ConstantValue.exactly(level.toFloat())),
		)
		return entry
	}

	fun id(path: String): Identifier = Identifier.fromNamespaceAndPath(MOD_ID, path)
}
