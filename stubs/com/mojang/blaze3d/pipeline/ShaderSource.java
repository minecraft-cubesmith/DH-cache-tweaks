package com.mojang.blaze3d.pipeline;
public interface ShaderSource extends AutoCloseable { String getShader(net.minecraft.resources.Identifier name, com.mojang.renderpearl.api.pipeline.ShaderType type); CachedIncludeSource getInclude(net.minecraft.resources.Identifier name); void close(); class CachedIncludeSource { } }
