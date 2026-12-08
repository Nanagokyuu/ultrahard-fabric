package com.nanagokyuu.ultrahard.mixin.client;

import com.nanagokyuu.ultrahard.client.animation.ProceduralMobAnimator;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.monster.ravager.RavagerModel;
import net.minecraft.client.renderer.entity.state.RavagerRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RavagerModel.class)
public abstract class RavagerModelMixin {
	@Shadow @Final private ModelPart neck;
	@Shadow @Final private ModelPart head;
	@Shadow @Final private ModelPart mouth;
	@Shadow @Final private ModelPart rightFrontLeg;
	@Shadow @Final private ModelPart leftFrontLeg;

	@Inject(
			method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/RavagerRenderState;)V",
			at = @At("TAIL")
	)
	private void ultrahard$applyRavagerPose(RavagerRenderState state, CallbackInfo ci) {
		ProceduralMobAnimator.applyRavager(neck, head, mouth, rightFrontLeg, leftFrontLeg, state);
	}
}
