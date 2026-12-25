package com.mojang.renderpearl.api.commands;
import com.mojang.renderpearl.api.textures.*;
public interface RenderPass extends com.mojang.renderpearl.util.UncheckedAutoCloseable { void setPipeline(com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline p); void setUniform(String n, GpuTextureView v, GpuSampler s); void setUniform(String n, com.mojang.renderpearl.api.buffers.GpuBuffer b); void draw(int a, int b, int c, int d); record RenderArea(int x, int y, int width, int height) { } }
