package io.github.horizoncache.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainRenderPass;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import com.seibel.distanthorizons.api.objects.util.IDhApiReadOnlyList;
import io.github.horizoncache.HorizonCache;
import net.irisshaders.iris.compat.dh.DHCompatInternal;
import net.irisshaders.iris.compat.dh.IrisDhProgram;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.shadows.ShadowRenderingState;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The place where Iris draws the terrain of Distant Horizons with a shader pack. */
@Mixin(value = DHCompatInternal.class, remap = false)
public abstract class DHCompatInternalMixin {
    @Shadow
    @Final
    private IrisRenderingPipeline pipeline;
    @Shadow
    private IrisDhProgram terrain;
    @Shadow
    private IrisDhProgram water;

    @Shadow
    public abstract GpuTextureView getDepthTexture(boolean opaque);

    @WrapMethod(method = "renderTerrain")
    private void horizoncache$split(DhApiRenderParam params, EDhApiTerrainRenderPass pass, IDhApiReadOnlyList<?> buffers,
                                    Operation<Void> original) {
        if (terrain == null || ShadowRenderingState.areShadowsCurrentlyBeingRendered()) {
            original.call(params, pass, buffers);
            return;
        }
        boolean opaque = pass == EDhApiTerrainRenderPass.OPAQUE || pass == EDhApiTerrainRenderPass.OPAQUE_WITHOUT_SSAO;
        if (!opaque && water != null) {
            HorizonCache.drawWater(pipeline, water.getFramebuffer(), horizoncache$depths(), pass, buffers,
                (kind, sections) -> original.call(params, kind, sections));
            return;
        }
        HorizonCache.draw(pipeline, terrain.getFramebuffer(), pass, buffers,
            (kind, sections) -> original.call(params, kind, sections));
    }

    /** Returns null if another version of Iris keeps them somewhere else. Water is drawn in every frame then. */
    @Unique
    private HorizonCache.Depths horizoncache$depths() {
        try {
            GpuTexture chunks = ((IrisRenderingPipelineAccessor) pipeline).horizoncache$renderTargets()
                .getDepthTextureNoTranslucents();
            return new HorizonCache.Depths(getDepthTexture(true),
                Minecraft.getInstance().gameRenderer.mainRenderTarget().getDepthTextureView(), chunks);
        } catch (LinkageError error) {
            return null;
        }
    }

    @WrapOperation(method = "renderTerrain", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/Camera;position()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 horizoncache$position(Camera camera, Operation<Vec3> original) {
        return HorizonCache.position(original.call(camera));
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void horizoncache$forget(CallbackInfo info) {
        HorizonCache.pipelineDeleted();
    }
}
