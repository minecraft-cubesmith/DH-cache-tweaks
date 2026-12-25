package com.mojang.renderpearl.api.commands;
import com.mojang.renderpearl.api.textures.GpuTextureView;
public final class RenderPassDescriptor { public static native Builder builder(java.util.function.Supplier<String> n, com.mojang.renderpearl.api.pipeline.RenderPassLayout l); public static class Builder { public native GpuTextureView withAttachment(GpuTextureView v); public native RenderPassDescriptor build(RenderPass.RenderArea a); } }
