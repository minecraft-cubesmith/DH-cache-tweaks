package com.mojang.renderpearl.api.pipeline;
public interface CompiledRenderPipeline extends com.mojang.renderpearl.util.UncheckedAutoCloseable { boolean isClosed(); interface Pending { CompiledRenderPipeline finishCompile(); } }
