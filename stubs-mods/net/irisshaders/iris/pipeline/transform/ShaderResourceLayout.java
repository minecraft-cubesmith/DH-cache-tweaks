package net.irisshaders.iris.pipeline.transform;
public record ShaderResourceLayout(java.util.Map<String, Uniform> uniforms) { public record Uniform(int offset) { } }
