package net.irisshaders.iris.uniforms.buffer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import net.irisshaders.iris.pipeline.transform.ShaderResourceLayout;

/** The values that the terrain of the scene needs, in a buffer like the one of Iris. */
public class FrameUniforms {
    private static final int SIZE = 224;
    public ByteBuffer data = ByteBuffer.allocateDirect(SIZE).order(ByteOrder.nativeOrder());
    private GpuBuffer buffer;

    public ShaderResourceLayout getLayout() {
        return new ShaderResourceLayout(Map.of("taaOffset", new ShaderResourceLayout.Uniform(0),
            "vpdhRenderShare", new ShaderResourceLayout.Uniform(8), "skyColor", new ShaderResourceLayout.Uniform(16),
            "sunAngle", new ShaderResourceLayout.Uniform(28), "gbufferModelView", new ShaderResourceLayout.Uniform(32),
            "gbufferModelViewInverse", new ShaderResourceLayout.Uniform(96),
            "dhProjection", new ShaderResourceLayout.Uniform(160)));
    }

    public ByteBuffer data() {
        return data;
    }

    /** Uploads the values once per frame. */
    public void beginFrame() {
        if (buffer == null) {
            buffer = RenderSystem.getDevice().createBuffer(() -> "frame",
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, SIZE);
        }
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(buffer.slice(), data);
    }

    public GpuBufferSlice snapshot() {
        return buffer.slice();
    }
}
