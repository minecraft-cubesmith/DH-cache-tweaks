package io.github.horizoncache.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import io.github.horizoncache.Faces;
import io.github.horizoncache.HiddenFaces;
import io.github.horizoncache.Uploads;
import java.nio.ByteBuffer;
import net.irisshaders.iris.compat.dh.IrisDhVertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** The place where Iris gets new vertices from Distant Horizons. */
@Mixin(value = IrisDhVertexBuffer.class, remap = false)
public abstract class IrisDhVertexBufferMixin implements Uploads {
    @Unique
    private static int horizoncache$uploads;
    @Unique
    private int horizoncache$upload;
    @Shadow
    private GpuBuffer vertices;

    @WrapMethod(method = "uploadVertexBuffer")
    private void horizoncache$look(ByteBuffer data, int vertexCount, Operation<Void> original) {
        Faces faces = HiddenFaces.read(data, vertexCount);
        original.call(data, vertexCount);
        HiddenFaces.uploaded(vertices, faces);
        horizoncache$upload = ++horizoncache$uploads;
    }

    @Override
    public int horizoncache$upload() {
        return horizoncache$upload;
    }
}
