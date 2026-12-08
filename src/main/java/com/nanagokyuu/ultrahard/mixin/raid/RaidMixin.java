package com.nanagokyuu.ultrahard.mixin.raid;

import com.nanagokyuu.ultrahard.config.UltraHardConfigs;
import com.nanagokyuu.ultrahard.difficulty.UltraHardDifficulties;
import com.nanagokyuu.ultrahard.mixin.accessor.RaidRaiderTypeAccessor;
import com.nanagokyuu.ultrahard.raid.UltraHardRaidContribution;
import com.nanagokyuu.ultrahard.raid.UltraHardRaidRewards;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 接管超困难八波袭击的最终波阵容与奖励：
 * - 修复旧版未校验总波次就把其他难度袭击的额外奖励波（isBonusWave）清零的越权缺陷；
 * - 最终波发奖要求玩家不仅在场，还必须对最终波袭击者造成过真实伤害贡献，杜绝躲土盒子挂机 5 秒领奖。
 */
@Mixin(Raid.class)
public abstract class RaidMixin {
	@Shadow
	@Final
	private int numGroups;
	@Shadow
	private int groupsSpawned;
	@Unique
	private boolean ultrahard$eighthWaveRewardsGranted;
	@Unique
	private final Map<UUID, Integer> ultrahard$finalWavePresenceTicks = new HashMap<>();
	@Unique
	private final Set<UUID> ultrahard$finalWaveParticipants = new HashSet<>();

	@Inject(method = "getNumGroups", at = @At("HEAD"), cancellable = true)
	private void ultrahard$hardGroups(Difficulty difficulty, CallbackInfoReturnable<Integer> cir) {
		if (UltraHardDifficulties.isUltraHard(difficulty)) {
			cir.setReturnValue(UltraHardConfigs.getValues().getRaidGroups());
		}
	}

	@Inject(method = "getDefaultNumSpawns", at = @At("HEAD"), cancellable = true)
	private void ultrahard$customEighthWave(
			@Coerce Object raiderType,
			int wav,
			boolean isBonusWave,
			CallbackInfoReturnable<Integer> cir
	) {
		int targetGroups = UltraHardConfigs.getValues().getRaidGroups();
		// 只接管超困难总波次（默认 8 波），不再误伤普通/困难难度的袭击奖励波！
		if (this.numGroups < targetGroups) {
			return;
		}
		if (isBonusWave) {
			cir.setReturnValue(0);
			return;
		}
		if (wav != targetGroups) {
			return;
		}

		var type = ((RaidRaiderTypeAccessor) raiderType).ultrahard$getEntityType();
		var config = UltraHardConfigs.getValues();
		if (type == EntityTypes.PILLAGER) cir.setReturnValue(config.getEighthWavePillagers());
		else if (type == EntityTypes.VINDICATOR) cir.setReturnValue(config.getEighthWaveVindicators());
		else if (type == EntityTypes.WITCH) cir.setReturnValue(config.getEighthWaveWitches());
		else if (type == EntityTypes.EVOKER) cir.setReturnValue(config.getEighthWaveEvokers());
		else if (type == EntityTypes.RAVAGER) cir.setReturnValue(config.getEighthWaveRavagers());
		else cir.setReturnValue(0);
	}

	@Inject(method = "getPotentialBonusSpawns", at = @At("HEAD"), cancellable = true)
	private void ultrahard$disableFinalWaveBonusSpawns(
			@Coerce Object raiderType,
			net.minecraft.util.RandomSource random,
			int wav,
			net.minecraft.world.DifficultyInstance difficulty,
			boolean isBonusWave,
			CallbackInfoReturnable<Integer> cir
	) {
		int targetGroups = UltraHardConfigs.getValues().getRaidGroups();
		if (this.numGroups >= targetGroups && wav >= targetGroups) {
			cir.setReturnValue(0);
		}
	}

	@Inject(method = "spawnGroup", at = @At("TAIL"))
	private void ultrahard$addPillagerRider(ServerLevel level, BlockPos pos, CallbackInfo ci) {
		int targetGroups = UltraHardConfigs.getValues().getRaidGroups();
		if (!UltraHardDifficulties.isUltraHard(level)
				|| this.numGroups != targetGroups
				|| this.groupsSpawned != targetGroups) {
			return;
		}

		Raid raid = (Raid) (Object) this;
		Ravager mount = raid.getAllRaiders().stream()
				.filter(raider -> raider instanceof Ravager && raider.getWave() == this.numGroups)
				.map(raider -> (Ravager) raider)
				.filter(ravager -> ravager.getPassengers().stream()
						.anyMatch(passenger -> passenger.getType() == EntityTypes.VINDICATOR))
				.findFirst()
				.orElse(null);
		if (mount == null) return;
		mount.getPassengers().stream()
				.filter(passenger -> passenger.getType() == EntityTypes.VINDICATOR)
				.findFirst()
				.ifPresent(passenger -> passenger.discard());

		Raider rider = EntityTypes.PILLAGER.create(level, EntitySpawnReason.EVENT);
		if (rider == null) return;
		raid.joinRaid(level, this.numGroups, rider, pos, false);
		rider.snapTo(pos, 0.0F, 0.0F);
		rider.startRiding(mount, false, false);
		raid.updateBossbar();
	}

	@Unique
	private void ultrahard$trackFinalWaveParticipants(ServerLevel level, Raid raid) {
		if (this.numGroups != UltraHardConfigs.getValues().getRaidGroups()) return;
		var finalRaiders = raid.getAllRaiders().stream()
				.filter(raider -> raider.isAlive() && raider.getWave() == this.numGroups)
				.toList();
		if (finalRaiders.isEmpty()) return;
		for (ServerPlayer player : level.players()) {
			if (player.isCreative() || player.isSpectator()) continue;
			boolean nearby = finalRaiders.stream().anyMatch(raider -> raider.distanceToSqr(player) <= 64.0 * 64.0);
			if (!nearby) continue;
			int ticks = this.ultrahard$finalWavePresenceTicks.merge(player.getUUID(), 1, Integer::sum);
			if (ticks >= 100 && UltraHardRaidContribution.hasContributed(raid, player.getUUID())) {
				this.ultrahard$finalWaveParticipants.add(player.getUUID());
			}
		}
	}

	@Inject(method = "tick", at = @At("TAIL"))
	private void ultrahard$rewardEighthWaveVictory(ServerLevel level, CallbackInfo ci) {
		Raid raid = (Raid) (Object) this;
		if (!this.ultrahard$eighthWaveRewardsGranted) {
			this.ultrahard$trackFinalWaveParticipants(level, raid);
		}
		if (raid.isOver() && !raid.isVictory()) {
			UltraHardRaidContribution.clearRaid(raid);
			return;
		}
		if (ultrahard$eighthWaveRewardsGranted
				|| !UltraHardDifficulties.isUltraHard(level)
				|| this.numGroups < UltraHardConfigs.getValues().getRaidGroups()
				|| !raid.isVictory()) {
			return;
		}

		ultrahard$eighthWaveRewardsGranted = true;
		for (UUID uuid : this.ultrahard$finalWaveParticipants) {
			boolean giveApple = level.getRandom().nextFloat()
					< UltraHardConfigs.getValues().getEighthWaveEnchantedGoldenAppleChance();
			UltraHardRaidRewards.queue(level, uuid, giveApple);
			ServerPlayer player = level.getServer().getPlayerList().getPlayer(uuid);
			if (player != null) UltraHardRaidRewards.deliver(player);
		}
		UltraHardRaidContribution.clearRaid(raid);
	}
}
