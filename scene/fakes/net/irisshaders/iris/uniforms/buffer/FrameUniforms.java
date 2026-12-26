package net.irisshaders.iris.uniforms.buffer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import net.irisshaders.iris.pipeline.transform.ShaderResourceLayout;

/** The offset for anti-aliasing and the used share of the textures, in a buffer like the one of Iris. */
public class FrameUniforms {
    public ByteBuffer data = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder());
    private GpuBuffer buffer;

    public ShaderResourceLayout getLayout() {
        return new ShaderResourceLayout(Map.of("taaOffset", new ShaderResourceLayout.Uniform(0),
            "vpdhRenderShare", new ShaderResourceLayout.Uniform(8)));
    }

    public ByteBuffer data() {
        return data;
    }

    /** Uploads the values once per frame. */
    public void beginFrame() {
        if (buffer == null) {
            buffer = RenderSystem.getDevice().createBuffer(() -> "frame",
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 32);
        }
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(buffer.slice(), data);
    }

    public GpuBufferSlice snapshot() {
        return buffer.slice();
    }
}
