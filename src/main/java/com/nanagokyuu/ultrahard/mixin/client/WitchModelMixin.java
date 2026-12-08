package com.nanagokyuu.ultrahard.mixin.client;

import com.nanagokyuu.ultrahard.client.animation.ProceduralMobAnimator;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.monster.witch.WitchModel;
import net.minecraft.client.renderer.entity.state.WitchRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WitchModel.class)
public abstract class WitchModelMixin {
	@Shadow @Final private ModelPart head;
	@Shadow @Final private ModelPart arms;
	@Shadow @Final protected ModelPart nose;

	@Inject(
			method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/WitchRenderState;)V",
			at = @At("TAIL")
	)
	private void ultrahard$applyWitchPose(WitchRenderState state, CallbackInfo ci) {
		ProceduralMobAnimator.applyWitch(head, arms, nose, state);
	}
}
