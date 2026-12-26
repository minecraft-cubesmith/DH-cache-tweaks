package com.mojang.renderpearl.api.buffers;
public interface GpuBuffer extends com.mojang.renderpearl.util.UncheckedAutoCloseable { int USAGE_COPY_DST = 8; int USAGE_UNIFORM = 128; default GpuBufferSlice slice() { return null; } }
