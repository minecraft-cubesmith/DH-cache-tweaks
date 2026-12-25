package net.irisshaders.iris.compat.dh;
public class IrisDhProgram {
    public native net.irisshaders.iris.targets.RenderFramebuffer getFramebuffer();
    public record Draw(com.mojang.renderpearl.api.buffers.GpuBuffer vertices, com.mojang.renderpearl.api.buffers.GpuBuffer indices, com.mojang.renderpearl.api.pipeline.IndexType indexType, int count,
        float offsetX, float offsetY, float offsetZ, int skyLight, int blockLight) { }
}
