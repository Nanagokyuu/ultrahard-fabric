package com.nanagokyuu.ultrahard.mixin.client;

import com.nanagokyuu.ultrahard.client.animation.ProceduralMobAnimator;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.monster.creeper.CreeperModel;
import net.minecraft.client.renderer.entity.state.CreeperRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CreeperModel.class)
public abstract class CreeperModelMixin {
	@Shadow @Final private ModelPart head;

	@Inject(
			method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/CreeperRenderState;)V",
			at = @At("TAIL")
	)
	private void ultrahard$applyCreeperPose(CreeperRenderState state, CallbackInfo ci) {
		ProceduralMobAnimator.applyCreeper(head, state);
	}
}
