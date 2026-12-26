package io.github.horizoncache;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.irisshaders.iris.uniforms.buffer.FrameUniforms;

/**
 * The offset by which a shader pack moves the whole image in every frame for its anti-aliasing.
 *
 * <p>It is the only thing that differs between two images of the same terrain from the same place. An
 * image that is kept for several frames must not have it: each redraw would hit other faces.
 */
final class AntiAliasing {
    private static final String NAME = "taaOffset";
    private static final int SIZE = 8;

    private final ByteBuffer none = ByteBuffer.allocateDirect(SIZE).order(ByteOrder.nativeOrder());
    private final ByteBuffer before = ByteBuffer.allocateDirect(SIZE).order(ByteOrder.nativeOrder());
    private GpuBuffer unused;
    private GpuBufferSlice place;

    /** Whether the shader pack has such an offset. */
    static boolean exists(FrameUniforms uniforms) {
        return uniforms.getLayout().uniforms().containsKey(NAME);
    }

    /** What is drawn after this has no offset. */
    void pause(FrameUniforms uniforms) {
        int start = uniforms.getLayout().uniforms().get(NAME).offset();
        before.clear();
        before.putLong(0, uniforms.data().getLong(start));
        none.clear();
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        if (unused == null) {
            unused = RenderSystem.getDevice().createBuffer(() -> "Horizon Cache / wait",
                GpuBuffer.USAGE_COPY_DST, SIZE);
        }
        // The game lets everything finish after a copy, but not before one. Earlier passes may still
        // read the old offset, so this copy comes first.
        encoder.writeToBuffer(unused.slice(), none);
        none.clear();
        place = uniforms.snapshot().slice(start, SIZE);
        encoder.writeToBuffer(place, none);
    }

    /** Everything after this has the offset of the shader pack again. */
    void resume() {
        if (place == null) {
            return;
        }
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        none.clear();
        encoder.writeToBuffer(unused.slice(), none);
        before.clear();
        encoder.writeToBuffer(place, before);
        place = null;
    }
}
