package com.mojang.renderpearl.api.textures;
public interface GpuTexture extends com.mojang.renderpearl.util.UncheckedAutoCloseable { int USAGE_COPY_DST = 1; int USAGE_TEXTURE_BINDING = 4; int getWidth(int m); int getHeight(int m); com.mojang.renderpearl.api.GpuFormat getFormat(); }
