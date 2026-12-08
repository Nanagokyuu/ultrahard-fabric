package com.nanagokyuu.ultrahard.mixin.client;

import com.nanagokyuu.ultrahard.client.animation.ProceduralMobAnimator;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.monster.enderman.EndermanModel;
import net.minecraft.client.renderer.entity.state.EndermanRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EndermanModel.class)
public abstract class EndermanModelMixin {
	@Inject(
			method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/EndermanRenderState;)V",
			at = @At("TAIL")
	)
	private void ultrahard$applyEndermanPose(EndermanRenderState state, CallbackInfo ci) {
		ProceduralMobAnimator.applyHumanoid((HumanoidModel<?>) (Object) this, state);
	}
}
