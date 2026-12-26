package com.mojang.renderpearl.api.textures;
public interface GpuTexture extends com.mojang.renderpearl.util.UncheckedAutoCloseable { int USAGE_COPY_DST = 1; int USAGE_COPY_SRC = 2; int USAGE_TEXTURE_BINDING = 4; int USAGE_RENDER_ATTACHMENT = 8; int getWidth(int m); int getHeight(int m); com.mojang.renderpearl.api.GpuFormat getFormat(); }
