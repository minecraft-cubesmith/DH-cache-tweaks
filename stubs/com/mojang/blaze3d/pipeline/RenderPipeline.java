package com.mojang.blaze3d.pipeline;
import com.mojang.renderpearl.api.pipeline.*;
import net.minecraft.resources.Identifier;
public class RenderPipeline {
  public static native Builder builder(Snippet... snippets);
  public static class Snippet { }
  public static class Builder {
    public native Builder withLocation(Identifier i); public native Builder withFragmentShader(Identifier i); public native Builder withVertexShader(Identifier i);
    public native Builder withShaderDefine(String n, int v); public native Builder withBindGroupLayout(BindGroupLayout l); public native Builder withCull(boolean c);
    public native Builder withColorTargetState(int i, ColorTargetState s); public native Builder withDepthStencilState(DepthStencilState s);
    public native Builder withPrimitiveTopology(PrimitiveTopology t); public native RenderPipeline build();
  }
}
