package com.mojang.renderpearl.api.device;
import com.mojang.renderpearl.api.textures.*;
public interface GpuDevice {
  com.mojang.renderpearl.api.commands.CommandEncoder createCommandEncoder();
  GpuTexture createTexture(String n, int usage, com.mojang.renderpearl.api.GpuFormat f, int w, int h, int layers, int mips);
  GpuTextureView createTextureView(GpuTexture t);
  com.mojang.renderpearl.api.buffers.GpuBuffer createBuffer(java.util.function.Supplier<String> n, int usage, long size);
  com.mojang.renderpearl.api.buffers.GpuBuffer createBuffer(java.util.function.Supplier<String> n, int usage, java.nio.ByteBuffer d);
  com.mojang.renderpearl.api.commands.GpuQueryPool createTimestampQueryPool(int size);
  DeviceInfo getDeviceInfo();
}
