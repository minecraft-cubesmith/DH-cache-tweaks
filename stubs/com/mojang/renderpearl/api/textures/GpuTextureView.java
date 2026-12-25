package com.mojang.renderpearl.api.textures;
public interface GpuTextureView extends com.mojang.renderpearl.util.UncheckedAutoCloseable { GpuTexture texture(); int getWidth(int m); int getHeight(int m); }
