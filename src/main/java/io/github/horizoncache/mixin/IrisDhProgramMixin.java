package io.github.horizoncache.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.horizoncache.HiddenFaces;
import io.github.horizoncache.HorizonCache;
import java.util.List;
import net.irisshaders.iris.backend.IrisRenderPass;
import net.irisshaders.iris.compat.dh.IrisDhProgram;
import net.irisshaders.iris.targets.RenderFramebuffer;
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

    /** The image that is kept is drawn into textures of the mod. */
    @WrapOperation(method = "drawBatch", at = @At(value = "INVOKE",
        target = "Lnet/irisshaders/iris/targets/RenderFramebuffer;getColorViews()Ljava/util/List;"))
    private List<GpuTextureView> horizoncache$colors(RenderFramebuffer framebuffer,
                                                     Operation<List<GpuTextureView>> original) {
        return HorizonCache.colors(original.call(framebuffer));
    }

    @WrapOperation(method = "drawBatch", at = @At(value = "INVOKE",
        target = "Lnet/irisshaders/iris/targets/RenderFramebuffer;getDepthView()Lcom/mojang/renderpearl/api/textures/GpuTextureView;"))
    private GpuTextureView horizoncache$depth(RenderFramebuffer framebuffer, Operation<GpuTextureView> original) {
        return HorizonCache.depth(original.call(framebuffer));
    }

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
        boolean terrain = draw != null && !generic && !shadow;
        if (terrain && HiddenFaces.isCovered(draw.vertices(), count, draw.offsetX(), draw.offsetY(), draw.offsetZ())) {
            return;
        }
        if (terrain && translucent) {
            HorizonCache.countWater(count);
        }
        // Only opaque terrain is drawn without its back faces, and shadows have another camera.
        if (!terrain || translucent || instances != 1 || first != 0 || offset != 0) {
            original.call(pass, count, instances, first, offset, firstInstance);
            return;
        }
        HiddenFaces.draw(draw.vertices(), count, draw.offsetX(), draw.offsetY(), draw.offsetZ(),
            (part, start) -> original.call(pass, part, instances, start, offset, firstInstance));
    }
}
