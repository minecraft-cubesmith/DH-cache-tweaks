package com.mojang.renderpearl.api.commands;
public interface CommandEncoder { RenderPass createRenderPass(RenderPassDescriptor d); void copyTextureToTexture(com.mojang.renderpearl.api.textures.GpuTexture a, com.mojang.renderpearl.api.textures.GpuTexture b, int mip, int dx, int dy, int sx, int sy, int w, int h); void writeTimestamp(GpuQueryPool p, int i); }
