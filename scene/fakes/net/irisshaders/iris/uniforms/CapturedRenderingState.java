package net.irisshaders.iris.uniforms;
public class CapturedRenderingState { public static final CapturedRenderingState INSTANCE = new CapturedRenderingState(); public org.joml.Matrix4f view; public org.joml.Matrix4fc getGbufferModelView() { return view; } }
