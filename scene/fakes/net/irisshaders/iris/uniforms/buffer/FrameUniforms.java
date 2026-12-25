package net.irisshaders.iris.uniforms.buffer;
import net.irisshaders.iris.pipeline.transform.ShaderResourceLayout;
public class FrameUniforms { public java.nio.ByteBuffer data = java.nio.ByteBuffer.allocateDirect(32).order(java.nio.ByteOrder.nativeOrder()); public ShaderResourceLayout getLayout() { return new ShaderResourceLayout(java.util.Map.of("taaOffset", new ShaderResourceLayout.Uniform(0), "vpdhRenderShare", new ShaderResourceLayout.Uniform(8))); } public java.nio.ByteBuffer data() { return data; } }
