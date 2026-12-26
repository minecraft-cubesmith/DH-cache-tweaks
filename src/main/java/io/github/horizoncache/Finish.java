package io.github.horizoncache;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import java.nio.ByteBuffer;

/** Lets the graphics card finish what it has begun, before something is overwritten that it may still read. */
final class Finish {
    private static GpuBuffer unused;

    private Finish() {
    }

    /** The game lets everything finish after a copy, but not before one. So this copies something unimportant. */
    static void earlierPasses() {
        if (unused == null) {
            unused = RenderSystem.getDevice().createBuffer(() -> "Horizon Cache / wait", GpuBuffer.USAGE_COPY_DST, 8);
        }
        RenderSystem.getDevice().createCommandEncoder().writeToBuffer(unused.slice(), ByteBuffer.allocateDirect(8));
    }
}
