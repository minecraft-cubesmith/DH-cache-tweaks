package com.mojang.renderpearl.api.buffers;
public record GpuBufferSlice(GpuBuffer buffer, long offset, long length) { public GpuBufferSlice slice(long offset, long length) { return null; } }
