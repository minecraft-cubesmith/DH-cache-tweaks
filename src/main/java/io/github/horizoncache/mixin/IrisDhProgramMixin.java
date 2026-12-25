package io.github.horizoncache.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.horizoncache.HiddenFaces;
import net.irisshaders.iris.backend.IrisRenderPass;
import net.irisshaders.iris.compat.dh.IrisDhProgram;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** The place where Iris sends the buffers of Distant Horizons to the graphics card. */
@Mixin(value = IrisDhProgram.class, remap = false)
public abstract class IrisDhProgramMixin {
    @Shadow
    @Final
    private boolean generic;
    @Shadow
    @Final
    private boolean shadow;
    @Shadow
    @Final
    private boolean translucent;
    @Unique
    private IrisDhProgram.Draw horizoncache$draw;

    /** Iris reads the number of indices right before it draws them. */
    @WrapOperation(method = "drawBatch", at = @At(value = "FIELD",
        target = "Lnet/irisshaders/iris/compat/dh/IrisDhProgram$Draw;count:I"))
    private int horizoncache$remember(IrisDhProgram.Draw draw, Operation<Integer> original) {
        horizoncache$draw = draw;
        return original.call(draw);
    }

    @WrapOperation(method = "drawBatch", at = @At(value = "INVOKE",
        target = "Lnet/irisshaders/iris/backend/IrisRenderPass;drawIndexed(IIIII)V"))
    private void horizoncache$skip(IrisRenderPass pass, int count, int instances, int first, int offset, int firstInstance,
                                   Operation<Void> original) {
        IrisDhProgram.Draw draw = horizoncache$draw;
        // Only opaque terrain is drawn without its back faces, and shadows have another camera.
        if (draw == null || generic || shadow || translucent || instances != 1 || first != 0 || offset != 0) {
            original.call(pass, count, instances, first, offset, firstInstance);
            return;
        }
        HiddenFaces.draw(draw.vertices(), count, draw.offsetX(), draw.offsetY(), draw.offsetZ(),
            (part, start) -> original.call(pass, part, instances, start, offset, firstInstance));
    }
}
