package com.nanagokyuu.ultrahard.elite

import com.nanagokyuu.ultrahard.UltraHardMod
import com.nanagokyuu.ultrahard.bloodmoon.BloodMoon
import com.nanagokyuu.ultrahard.combat.CombatMath
import com.nanagokyuu.ultrahard.combat.UltraHardCombatEffects
import com.nanagokyuu.ultrahard.config.UltraHardConfigs
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties
import java.util.Collections
import java.util.Random
import java.util.UUID
import java.util.WeakHashMap
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.ChatFormatting
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.tags.DamageTypeTags
import net.minecraft.tags.EntityTypeTags
import net.minecraft.tags.ItemTags
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.boss.enderdragon.EnderDragon
import net.minecraft.world.entity.boss.wither.WitherBoss
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.entity.monster.warden.Warden
import net.minecraft.world.entity.projectile.Projectile
import net.minecraft.world.entity.projectile.arrow.SpectralArrow
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.LightLayer
import net.minecraft.world.phys.Vec3

/**
 * 6 大可反制「精英原型」系统：
 * 1. 重甲（BULWARK）：正面减伤 40%，被斧头/背后偷袭/爆炸命中后“破防”并进入 4 秒易伤；
 * 2. 暗影（UMBRAL）：光照 <= 4 潜行隐身+提速，插火把/引燃/光灵箭立刻显形并陷入虚弱；
 * 3. 炽焰（BLAZING）：周期预警释放贴地火环（跳跃可躲），遇水/雨/雪球即刻熄灭并受水系反制伤；
 * 4. 招魂（NECROMANCER）：亡灵专属，每 12 秒吟唱召唤至多 2 只低血量骸骨侍从，击杀本体瞬间全部崩解；
 * 5. 狂猎（PREDATOR）：高速追击且攻击施加「破甲」，被精准招架陷入 2 秒大硬直；
 * 6. 汲魂（SIPHONING）：命中吸血并施加 3 秒禁疗，被盾牌格挡会遭反震扣血。
 *
 * 性能与经济修复：
 * - 通过 ENTITY_LOAD/UNLOAD 维护轻量活跃精英集合，彻底移除每 tick 遍历全服 allEntities；
 * - 仅玩家亲手击杀才掉落精英战利品，移除挂机刷怪塔白嫖附魔金苹果的漏洞。
 */
object EliteMob {
	private const val ELITE_TAG = "ultrahard_elite"
	private const val AFFIX_PREFIX = "ultrahard_affix_"
	private const val SUMMON_OWNER_PREFIX = "ultrahard_necro_owner_"
	private val PREDATOR_SPEED_ID = UltraHardMod.id("elite_predator_speed")

	private val trackedElites = WeakHashMap<ServerLevel, MutableSet<Mob>>()
	private val bulwarkBrokenUntil = WeakHashMap<Mob, Long>()
	private val blazingNextRingAt = WeakHashMap<Mob, Long>()
	private val blazingTelegraphEndAt = WeakHashMap<Mob, Long>()
	private val blazingExtinguishedUntil = WeakHashMap<Mob, Long>()
	private val necromancerNextSummonAt = WeakHashMap<Mob, Long>()
	private val necromancerMinions = HashMap<UUID, MutableList<java.lang.ref.WeakReference<Mob>>>()

	fun register() {
		ServerEntityEvents.ENTITY_LOAD.register { entity, level ->
			if (entity is Mob && isElite(entity)) {
				track(level, entity)
			}
		}
		ServerEntityEvents.ENTITY_UNLOAD.register { entity, level ->
			if (entity is Mob) untrack(level, entity)
		}
		ServerLivingEntityEvents.AFTER_DEATH.register { entity, source ->
			if (entity is Mob) {
				val level = entity.level() as? ServerLevel
				if (level != null) untrack(level, entity)
				if (hasAffix(entity, EliteAffix.NECROMANCER) && level != null) {
					collapseMinions(entity, level)
				}
				if (isElite(entity)) {
					val killer = resolvePlayerKiller(source)
					if (killer != null && !killer.isCreative && !killer.isSpectator) {
						dropPlayerKillReward(entity, killer)
					}
				}
			}
		}
		ServerTickEvents.END_SERVER_TICK.register { server ->
			for (level in server.allLevels) {
				if (!UltraHardDifficulties.isUltraHard(level)) continue
				val set = trackedElites[level] ?: continue
				val now = level.gameTime
				val iterator = set.iterator()
				while (iterator.hasNext()) {
					val mob = iterator.next()
					if (!mob.isAlive || mob.isRemoved) {
						iterator.remove()
						continue
					}
					tickElite(level, mob, now)
				}
			}
		}
	}

	@JvmStatic
	fun assignOnSpawn(mob: Mob) {
		val level = mob.level() as? ServerLevel ?: return
		if (!UltraHardDifficulties.isUltraHard(level) || isBoss(mob) || !isMonster(mob) || mob.entityTags().contains(ELITE_TAG)) return
		if (mob.entityTags().any { it.startsWith(SUMMON_OWNER_PREFIX) }) return
		mob.addTag(ELITE_TAG)

		val config = UltraHardConfigs.values
		val bloodMoonMult = if (BloodMoon.isBloodMoon(level)) config.eliteBloodMoonChanceMultiplier else 1.0f
		val count = EliteRules.rollAffixCount(
			roll = mob.random.nextFloat(),
			singleChance = config.eliteSingleChance,
			doubleChance = config.eliteDoubleChance,
			tripleChance = config.eliteTripleChance,
			chanceMultiplier = bloodMoonMult,
		)
		if (count == 0) return

		val pool = EliteAffix.entries.toMutableList()
		Collections.shuffle(pool, Random(mob.random.nextLong()))
		val selected = EliteRules.selectAffixes(count, mob.`is`(EntityTypeTags.UNDEAD), pool)
		if (selected.isEmpty()) return

		selected.forEach { mob.addTag(AFFIX_PREFIX + it.id) }
		configure(mob)
		setDisplayName(mob)
		track(level, mob)
	}

	fun isElite(mob: Mob): Boolean = mob.entityTags().contains(ELITE_TAG) && EliteAffix.entries.any { hasAffix(mob, it) }

	fun isBlazing(mob: Mob): Boolean = hasAffix(mob, EliteAffix.BLAZING)

	fun isPredator(mob: Mob): Boolean = hasAffix(mob, EliteAffix.PREDATOR)

	fun activeEliteCount(level: ServerLevel): Int = trackedElites[level]?.count { it.isAlive } ?: 0

	fun bonusExperience(entity: Entity): Int {
		val mob = entity as? Mob ?: return 0
		return EliteAffix.entries.count { hasAffix(mob, it) } * UltraHardConfigs.values.eliteExperiencePerAffix
	}

	/** 供无损伤害管线调用：处理「重甲」正面减伤/破防易伤，以及「暗影」被光灵箭显形克制。 */
	fun modifyIncomingDamage(mob: Mob, level: ServerLevel, source: DamageSource, amount: Float): Float {
		var result = amount
		val now = level.gameTime

		// 光灵箭克制暗影精英：立刻破隐、附加发光与虚弱并造成 +35% 克制伤害。
		if (hasAffix(mob, EliteAffix.UMBRAL) && source.directEntity is SpectralArrow) {
			exposeUmbral(mob, level)
			result *= 1.35f
		}

		if (hasAffix(mob, EliteAffix.BULWARK)) {
			val broken = now < (bulwarkBrokenUntil[mob] ?: Long.MIN_VALUE)
			val isFrontal = isFrontalAttack(mob, source)
			val breaksGuard = source.`is`(DamageTypeTags.IS_EXPLOSION) ||
				!isFrontal ||
				(source.directEntity as? ServerPlayer)?.mainHandItem?.`is`(ItemTags.AXES) == true

			if (!broken && breaksGuard) {
				bulwarkBrokenUntil[mob] = now + 80L
				level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.IRON_GOLEM_DAMAGE, mob.soundSource, 0.9f, 1.35f)
				level.sendParticles(ParticleTypes.CRIT, mob.x, mob.y + mob.bbHeight * 0.6, mob.z, 12, 0.35, 0.35, 0.35, 0.08)
				(source.entity as? ServerPlayer)?.sendOverlayMessage(Component.translatable("message.ultrahard.bulwark_broken"))
				result *= CombatMath.bulwarkDamageMultiplier(isBroken = true, isFrontalHit = false)
			} else {
				val mult = CombatMath.bulwarkDamageMultiplier(isBroken = broken, isFrontalHit = isFrontal)
				if (mult < 1.0f) {
					level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.SHIELD_BLOCK.value(), mob.soundSource, 0.65f, 1.25f)
					level.sendParticles(ParticleTypes.ELECTRIC_SPARK, mob.x, mob.y + mob.bbHeight * 0.6, mob.z, 5, 0.25, 0.25, 0.25, 0.04)
				}
				result *= mult
			}
		}

		return maxOf(result, if (amount > 0.0f) 0.5f else 0.0f)
	}

	/** 雪球/水熄灭炽焰精英的火环并进入短暂冷却。 */
	fun extinguishBlazing(mob: Mob, level: ServerLevel) {
		val now = level.gameTime
		blazingExtinguishedUntil[mob] = now + 100L
		blazingTelegraphEndAt.remove(mob)
		blazingNextRingAt[mob] = now + 120L
		mob.clearFire()
		level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.FIRE_EXTINGUISH, mob.soundSource, 0.9f, 1.1f)
		level.sendParticles(ParticleTypes.LARGE_SMOKE, mob.x, mob.y + mob.bbHeight * 0.5, mob.z, 10, 0.35, 0.35, 0.35, 0.04)
	}

	fun onEliteHitTarget(elite: Mob, victim: ServerPlayer, damageTaken: Float) {
		if (hasAffix(elite, EliteAffix.SIPHONING)) {
			elite.heal(damageTaken * 0.35f)
			victim.addEffect(MobEffectInstance(UltraHardCombatEffects.HEAL_SUPPRESSED, 60, 0, false, true, true))
		}
		if (hasAffix(elite, EliteAffix.BLAZING) && elite.level().gameTime >= (blazingExtinguishedUntil[elite] ?: Long.MIN_VALUE)) {
			victim.igniteForSeconds(3.0f)
		}
	}

	/** 玩家普通举盾格挡精英攻击时的机制联动：格挡「汲魂」会反震并打断吸血。 */
	fun onEliteBlocked(elite: Mob, player: ServerPlayer, level: ServerLevel) {
		if (hasAffix(elite, EliteAffix.SIPHONING)) {
			elite.hurtServer(level, level.damageSources().thorns(player), 2.0f)
			level.sendParticles(ParticleTypes.DAMAGE_INDICATOR, elite.x, elite.y + elite.bbHeight * 0.6, elite.z, 4, 0.25, 0.25, 0.25, 0.05)
		}
	}

	/** 玩家精准招架精英攻击时的额外高回报反制。 */
	fun onEliteParried(elite: Mob, player: ServerPlayer, level: ServerLevel) {
		if (hasAffix(elite, EliteAffix.PREDATOR)) {
			elite.addEffect(MobEffectInstance(MobEffects.SLOWNESS, 45, 4, false, true, true))
			elite.addEffect(MobEffectInstance(MobEffects.WEAKNESS, 60, 1, false, true, true))
		}
		if (hasAffix(elite, EliteAffix.BULWARK)) {
			bulwarkBrokenUntil[elite] = level.gameTime + 80L
			player.sendOverlayMessage(Component.translatable("message.ultrahard.bulwark_broken"))
		}
	}

	fun onEliteDamagedByPlayer(elite: Mob, player: ServerPlayer, source: DamageSource, damageTaken: Float) {
		val level = elite.level() as? ServerLevel ?: return
		if (hasAffix(elite, EliteAffix.UMBRAL) && (elite.isOnFire || source.`is`(DamageTypeTags.IS_FIRE))) {
			exposeUmbral(elite, level)
		}
	}

	private fun tickElite(level: ServerLevel, mob: Mob, now: Long) {
		if (now % 10L == Math.floorMod(mob.id.toLong(), 10L)) {
			spawnAffixParticles(level, mob, now)
		}
		if (hasAffix(mob, EliteAffix.UMBRAL) && now % 10L == 0L) {
			tickUmbral(level, mob)
		}
		if (hasAffix(mob, EliteAffix.BLAZING)) {
			tickBlazing(level, mob, now)
		}
		if (hasAffix(mob, EliteAffix.NECROMANCER) && now % 20L == 0L) {
			tickNecromancer(level, mob, now)
		}
	}

	private fun tickUmbral(level: ServerLevel, mob: Mob) {
		val blockLight = level.getBrightness(LightLayer.BLOCK, mob.blockPosition())
		val glowing = mob.hasEffect(MobEffects.GLOWING)
		if (EliteRules.isUmbralExposed(blockLight, mob.isOnFire, glowing)) {
			if (mob.hasEffect(MobEffects.INVISIBILITY)) {
				exposeUmbral(mob, level)
			}
		} else if (EliteRules.isUmbralCloaked(blockLight, mob.isOnFire, glowing)) {
			mob.addEffect(MobEffectInstance(MobEffects.INVISIBILITY, 30, 0, true, false, false))
			mob.addEffect(MobEffectInstance(MobEffects.SPEED, 30, 0, true, false, false))
		}
	}

	private fun exposeUmbral(mob: Mob, level: ServerLevel) {
		mob.removeEffect(MobEffects.INVISIBILITY)
		mob.addEffect(MobEffectInstance(MobEffects.GLOWING, 100, 0, false, true, true))
		mob.addEffect(MobEffectInstance(MobEffects.WEAKNESS, 100, 0, false, true, true))
		level.sendParticles(ParticleTypes.ENCHANTED_HIT, mob.x, mob.y + mob.bbHeight * 0.6, mob.z, 10, 0.35, 0.4, 0.35, 0.05)
	}

	private fun tickBlazing(level: ServerLevel, mob: Mob, now: Long) {
		// 遇水或淋雨立刻熄灭并受水系反制伤害。
		if (mob.isInWaterOrRain) {
			if (now >= (blazingExtinguishedUntil[mob] ?: Long.MIN_VALUE)) {
				extinguishBlazing(mob, level)
				mob.hurtServer(level, level.damageSources().drown(), 3.0f)
			}
			return
		}
		if (now < (blazingExtinguishedUntil[mob] ?: Long.MIN_VALUE)) return

		val target = mob.target as? ServerPlayer ?: return
		if (!target.isAlive || mob.distanceToSqr(target) > 36.0) return

		val telegraphEnd = blazingTelegraphEndAt[mob]
		if (telegraphEnd != null) {
			// 预警期：脚下不断冒出火星环提示玩家起跳躲避
			if (now % 2L == 0L) {
				spawnFireRingParticles(level, mob.position(), 2.2)
			}
			if (now >= telegraphEnd) {
				blazingTelegraphEndAt.remove(mob)
				blazingNextRingAt[mob] = now + 100L
				releaseFireRing(level, mob)
			}
			return
		}

		val nextRing = blazingNextRingAt[mob] ?: (now + 60L).also { blazingNextRingAt[mob] = it }
		if (now >= nextRing) {
			blazingTelegraphEndAt[mob] = now + 16L
			level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.BLAZE_SHOOT, mob.soundSource, 0.7f, 0.85f)
		}
	}

	private fun releaseFireRing(level: ServerLevel, mob: Mob) {
		spawnFireRingParticles(level, mob.position(), 3.5)
		level.playSound(null, mob.x, mob.y, mob.z, SoundEvents.BLAZE_SHOOT, mob.soundSource, 0.9f, 1.25f)
		val radius = 3.5
		val victims = level.getEntities(mob, mob.boundingBox.inflate(radius, 1.2, radius)) {
			it is ServerPlayer && it.isAlive && !it.isCreative && !it.isSpectator
		}.filterIsInstance<ServerPlayer>()
		for (victim in victims) {
			val dx = victim.x - mob.x
			val dz = victim.z - mob.z
			if (dx * dx + dz * dz > radius * radius) continue
			// 贴地火环：玩家及时起跳（离地高度 > 0.45 格）即可无伤跳过！
			if (!victim.onGround() && victim.y > mob.y + 0.45) continue
			victim.hurtServer(level, level.damageSources().onFire(), 3.0f)
			victim.igniteForSeconds(2.5f)
		}
	}

	private fun spawnFireRingParticles(level: ServerLevel, center: Vec3, radius: Double) {
		val points = 16
		for (i in 0 until points) {
			val angle = i * (Math.PI * 2.0 / points)
			val px = center.x + kotlin.math.cos(angle) * radius
			val pz = center.z + kotlin.math.sin(angle) * radius
			level.sendParticles(ParticleTypes.FLAME, px, center.y + 0.2, pz, 1, 0.05, 0.05, 0.05, 0.01)
		}
	}

	private fun tickNecromancer(level: ServerLevel, mob: Mob, now: Long) {
		val target = mob.target as? ServerPlayer ?: return
		if (!target.isAlive || mob.distanceToSqr(target) > 256.0) return
		val nextAt = necromancerNextSummonAt[mob] ?: (now + 100L).also { necromancerNextSummonAt[mob] = it }
		if (now < nextAt) return

		val liveMinions = necromancerMinions.getOrPut(mob.uuid) { mutableListOf() }
		liveMinions.removeIf { ref -> ref.get()?.let { !it.isAlive || it.isRemoved } ?: true }
		if (liveMinions.size >= 2) {
			necromancerNextSummonAt[mob] = now + 80L
			return
		}

		necromancerNextSummonAt[mob] = now + 240L
		val toSpawn = 2 - liveMinions.size
		val ownerTag = SUMMON_OWNER_PREFIX + mob.uuid
		repeat(toSpawn) { index ->
			val minion = EntityTypes.SKELETON.create(level, EntitySpawnReason.TRIGGERED) ?: return@repeat
			val angle = (index * Math.PI) + mob.random.nextDouble() * 0.8
			val spawnPos = Vec3(mob.x + kotlin.math.cos(angle) * 1.4, mob.y, mob.z + kotlin.math.sin(angle) * 1.4)
			minion.setPos(spawnPos.x, spawnPos.y, spawnPos.z)
			minion.addTag(ownerTag)
			minion.getAttribute(Attributes.MAX_HEALTH)?.baseValue = 8.0
			minion.health = 8.0f
			minion.target = target
			level.addFreshEntity(minion)
			liveMinions.add(java.lang.ref.WeakReference(minion))
		}
		level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, mob.x, mob.y + 1.0, mob.z, 12, 0.5, 0.4, 0.5, 0.04)
	}

	private fun collapseMinions(owner: Mob, level: ServerLevel) {
		val list = necromancerMinions.remove(owner.uuid) ?: return
		for (ref in list) {
			val minion = ref.get() ?: continue
			if (minion.isAlive) {
				level.sendParticles(ParticleTypes.SOUL, minion.x, minion.y + 0.8, minion.z, 10, 0.3, 0.4, 0.3, 0.04)
				minion.discard()
			}
		}
	}

	private fun configure(mob: Mob) {
		if (hasAffix(mob, EliteAffix.PREDATOR)) {
			mob.getAttribute(Attributes.MOVEMENT_SPEED)?.addOrReplacePermanentModifier(
				AttributeModifier(PREDATOR_SPEED_ID, 0.16, AttributeModifier.Operation.ADD_MULTIPLIED_BASE),
			)
		}
	}

	private fun spawnAffixParticles(level: ServerLevel, mob: Mob, now: Long) {
		val particle = when {
			hasAffix(mob, EliteAffix.BLAZING) && now >= (blazingExtinguishedUntil[mob] ?: Long.MIN_VALUE) -> ParticleTypes.FLAME
			hasAffix(mob, EliteAffix.UMBRAL) -> ParticleTypes.SMOKE
			hasAffix(mob, EliteAffix.NECROMANCER) -> ParticleTypes.SOUL_FIRE_FLAME
			hasAffix(mob, EliteAffix.SIPHONING) -> ParticleTypes.CRIMSON_SPORE
			hasAffix(mob, EliteAffix.PREDATOR) -> ParticleTypes.DAMAGE_INDICATOR
			hasAffix(mob, EliteAffix.BULWARK) -> ParticleTypes.ENCHANT
			else -> return
		}
		level.sendParticles(particle, mob.x, mob.y + mob.bbHeight + 0.15, mob.z, 2, 0.2, 0.12, 0.2, 0.01)
	}

	private fun setDisplayName(mob: Mob) {
		val display = Component.empty()
		for (affix in EliteAffix.entries) {
			if (hasAffix(mob, affix)) {
				display.append(Component.translatable(affix.translationKey).withStyle(affixColor(affix)))
				display.append(Component.literal(" "))
			}
		}
		display.append(mob.type.description.copy().withStyle(ChatFormatting.WHITE))
		mob.customName = display
		mob.isCustomNameVisible = true
	}

	private fun affixColor(affix: EliteAffix): ChatFormatting = when (affix) {
		EliteAffix.BULWARK -> ChatFormatting.GOLD
		EliteAffix.UMBRAL -> ChatFormatting.DARK_PURPLE
		EliteAffix.BLAZING -> ChatFormatting.RED
		EliteAffix.NECROMANCER -> ChatFormatting.DARK_AQUA
		EliteAffix.PREDATOR -> ChatFormatting.YELLOW
		EliteAffix.SIPHONING -> ChatFormatting.DARK_RED
	}

	private fun isFrontalAttack(mob: Mob, source: DamageSource): Boolean {
		val attackerPos = source.sourcePosition ?: source.directEntity?.position() ?: return true
		val diff = attackerPos.subtract(mob.position())
		val horiz = Vec3(diff.x, 0.0, diff.z)
		val toAttacker = if (horiz.lengthSqr() < 1e-4) Vec3(1.0, 0.0, 0.0) else horiz.normalize()
		val yaw = Math.toRadians(mob.yRot.toDouble())
		val mobFacing = Vec3(-kotlin.math.sin(yaw), 0.0, kotlin.math.cos(yaw))
		return mobFacing.dot(toAttacker) > 0.15
	}

	private fun dropPlayerKillReward(mob: Mob, killer: ServerPlayer) {
		val level = mob.level() as? ServerLevel ?: return
		val config = UltraHardConfigs.values
		val affixCount = EliteAffix.entries.count { hasAffix(mob, it) }.coerceAtLeast(1)
		val bonusMult = 1.0f + (affixCount - 1) * 0.5f
		val roll = mob.random.nextFloat()

		val lifestealThreshold = (config.eliteLifestealBookChance * bonusMult).coerceAtMost(0.20f)
		val goldenAppleThreshold = lifestealThreshold + (config.eliteGoldenAppleChance * bonusMult).coerceAtMost(0.35f)
		val bookThreshold = goldenAppleThreshold + (config.eliteEnchantedBookChance * bonusMult).coerceAtMost(0.45f)

		val reward: ItemStack = when {
			roll < lifestealThreshold -> UltraHardMod.createLifestealBook(level, if (affixCount >= 3) 2 else 1)
			roll < goldenAppleThreshold -> ItemStack(Items.GOLDEN_APPLE)
			roll < bookThreshold -> randomEnchantedBook(level) ?: ItemStack(Items.EXPERIENCE_BOTTLE, 2 * affixCount)
			else -> ItemStack(Items.EXPERIENCE_BOTTLE, affixCount)
		}
		mob.spawnAtLocation(level, reward)
	}

	private fun randomEnchantedBook(level: ServerLevel): ItemStack? {
		val holder = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getRandom(level.random).orElse(null) ?: return null
		val enchantment = holder.value()
		return ItemStack(Items.ENCHANTED_BOOK).also {
			it.enchant(holder, level.random.nextInt(enchantment.minLevel, enchantment.maxLevel + 1))
		}
	}

	private fun resolvePlayerKiller(source: DamageSource): ServerPlayer? {
		(source.entity as? ServerPlayer)?.let { return it }
		val projectile = source.directEntity as? Projectile ?: return null
		return projectile.owner as? ServerPlayer
	}

	private fun track(level: ServerLevel, mob: Mob) {
		trackedElites.getOrPut(level) { Collections.newSetFromMap(WeakHashMap()) }.add(mob)
	}

	private fun untrack(level: ServerLevel, mob: Mob) {
		trackedElites[level]?.remove(mob)
	}

	fun hasAffix(mob: Mob, affix: EliteAffix): Boolean = mob.entityTags().contains(AFFIX_PREFIX + affix.id)
	private fun isMonster(entity: Entity): Boolean = entity is Enemy || entity is Monster
	private fun isBoss(entity: Entity): Boolean = entity is EnderDragon || entity is WitherBoss || entity is Warden

	fun clearAll() {
		trackedElites.clear()
		bulwarkBrokenUntil.clear()
		blazingNextRingAt.clear()
		blazingTelegraphEndAt.clear()
		blazingExtinguishedUntil.clear()
		necromancerNextSummonAt.clear()
		necromancerMinions.clear()
	}
}
